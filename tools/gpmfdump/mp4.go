package main

import (
	"encoding/binary"
	"fmt"
	"io"
)

type box struct {
	typ        string
	start, end int64
}

func readBoxes(r io.ReaderAt, start, end int64) ([]box, error) {
	var out []box
	hdr := make([]byte, 16)
	for pos := start; pos+8 <= end; {
		if _, err := r.ReadAt(hdr[:8], pos); err != nil {
			return nil, err
		}
		size := int64(binary.BigEndian.Uint32(hdr[0:4]))
		typ := string(hdr[4:8])
		hlen := int64(8)
		switch size {
		case 1:
			if _, err := r.ReadAt(hdr[8:16], pos+8); err != nil {
				return nil, err
			}
			size = int64(binary.BigEndian.Uint64(hdr[8:16]))
			hlen = 16
		case 0:
			size = end - pos
		}
		if size < hlen || pos+size > end {
			return nil, fmt.Errorf("битый бокс %q на %d", typ, pos)
		}
		out = append(out, box{typ, pos + hlen, pos + size})
		pos += size
	}
	return out, nil
}

func find(bs []box, typ string) (box, bool) {
	for _, b := range bs {
		if b.typ == typ {
			return b, true
		}
	}
	return box{}, false
}

func readPayload(r io.ReaderAt, b box) ([]byte, error) {
	buf := make([]byte, b.end-b.start)
	_, err := r.ReadAt(buf, b.start)
	return buf, err
}

type sample struct {
	offset int64
	size   uint32
	time   float64
	dur    float64
}

type gpmfTrack struct {
	samples  []sample
	duration float64
}

func findGPMF(r io.ReaderAt, fileSize int64) (*gpmfTrack, []box, error) {
	top, err := readBoxes(r, 0, fileSize)
	if err != nil {
		return nil, nil, err
	}
	moov, ok := find(top, "moov")
	if !ok {
		return nil, nil, fmt.Errorf("нет moov — это не MP4?")
	}
	moovKids, err := readBoxes(r, moov.start, moov.end)
	if err != nil {
		return nil, nil, err
	}
	var udtaKids []box
	if udta, ok := find(moovKids, "udta"); ok {
		udtaKids, _ = readBoxes(r, udta.start, udta.end)
	}

	for _, trak := range moovKids {
		if trak.typ != "trak" {
			continue
		}
		t, err := parseTrak(r, trak)
		if err != nil {
			return nil, nil, err
		}
		if t != nil {
			return t, udtaKids, nil
		}
	}
	return nil, udtaKids, fmt.Errorf("дорожка GPMF (gpmd) не найдена")
}

func parseTrak(r io.ReaderAt, trak box) (*gpmfTrack, error) {
	path := func(parent box, names ...string) (box, bool) {
		cur := parent
		for _, n := range names {
			kids, err := readBoxes(r, cur.start, cur.end)
			if err != nil {
				return box{}, false
			}
			next, ok := find(kids, n)
			if !ok {
				return box{}, false
			}
			cur = next
		}
		return cur, true
	}

	stsdB, ok := path(trak, "mdia", "minf", "stbl", "stsd")
	if !ok {
		return nil, nil
	}
	stsd, err := readPayload(r, stsdB)
	if err != nil || len(stsd) < 16 || string(stsd[12:16]) != "gpmd" {
		return nil, err
	}

	mdhdB, ok := path(trak, "mdia", "mdhd")
	if !ok {
		return nil, fmt.Errorf("нет mdhd у дорожки gpmd")
	}
	mdhd, err := readPayload(r, mdhdB)
	if err != nil {
		return nil, err
	}
	var timescale uint32
	var totalDur uint64
	if mdhd[0] == 1 {
		timescale = binary.BigEndian.Uint32(mdhd[20:24])
		totalDur = binary.BigEndian.Uint64(mdhd[24:32])
	} else {
		timescale = binary.BigEndian.Uint32(mdhd[12:16])
		totalDur = uint64(binary.BigEndian.Uint32(mdhd[16:20]))
	}

	get := func(name string) []byte {
		b, ok := path(trak, "mdia", "minf", "stbl", name)
		if !ok {
			return nil
		}
		p, _ := readPayload(r, b)
		return p
	}
	u32 := binary.BigEndian.Uint32

	stsz, stsc, stts := get("stsz"), get("stsc"), get("stts")
	if stsz == nil || stsc == nil || stts == nil {
		return nil, fmt.Errorf("неполная таблица сэмплов у дорожки gpmd")
	}

	fixed, n := u32(stsz[4:8]), u32(stsz[8:12])
	sizes := make([]uint32, n)
	for i := range sizes {
		if fixed != 0 {
			sizes[i] = fixed
		} else {
			sizes[i] = u32(stsz[12+4*i:])
		}
	}

	var chunkOff []int64
	if stco := get("stco"); stco != nil {
		for i := uint32(0); i < u32(stco[4:8]); i++ {
			chunkOff = append(chunkOff, int64(u32(stco[8+4*i:])))
		}
	} else if co64 := get("co64"); co64 != nil {
		for i := uint32(0); i < u32(co64[4:8]); i++ {
			chunkOff = append(chunkOff, int64(binary.BigEndian.Uint64(co64[8+8*i:])))
		}
	}

	type run struct{ first, per uint32 }
	var runs []run
	for i := uint32(0); i < u32(stsc[4:8]); i++ {
		e := stsc[8+12*i:]
		runs = append(runs, run{u32(e[0:4]), u32(e[4:8])})
	}

	samples := make([]sample, 0, n)
	si := 0
	for c := range chunkOff {
		per := uint32(0)
		for _, rr := range runs {
			if uint32(c+1) >= rr.first {
				per = rr.per
			}
		}
		off := chunkOff[c]
		for k := uint32(0); k < per && si < len(sizes); k++ {
			samples = append(samples, sample{offset: off, size: sizes[si]})
			off += int64(sizes[si])
			si++
		}
	}

	var t uint64
	si = 0
	for i := uint32(0); i < u32(stts[4:8]); i++ {
		e := stts[8+8*i:]
		cnt, delta := u32(e[0:4]), u32(e[4:8])
		for k := uint32(0); k < cnt && si < len(samples); k++ {
			samples[si].time = float64(t) / float64(timescale)
			samples[si].dur = float64(delta) / float64(timescale)
			t += uint64(delta)
			si++
		}
	}

	return &gpmfTrack{samples: samples, duration: float64(totalDur) / float64(timescale)}, nil
}
