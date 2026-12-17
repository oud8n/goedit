package main

import (
	"encoding/binary"
	"fmt"
	"math"
	"strings"
)

type klv struct {
	key      string
	typ      byte
	size     int
	repeat   int
	data     []byte
	children []*klv
}

func parseKLV(buf []byte) ([]*klv, error) {
	var out []*klv
	for len(buf) >= 8 {
		key := string(buf[0:4])
		if key == "\x00\x00\x00\x00" {
			break
		}
		k := &klv{
			key:    key,
			typ:    buf[4],
			size:   int(buf[5]),
			repeat: int(binary.BigEndian.Uint16(buf[6:8])),
		}
		n := k.size * k.repeat
		padded := (n + 3) &^ 3
		if 8+padded > len(buf) {
			return out, fmt.Errorf("запись %q выходит за границы", key)
		}
		k.data = buf[8 : 8+n]
		if k.typ == 0 {
			kids, err := parseKLV(k.data)
			if err != nil {
				return out, err
			}
			k.children = kids
		}
		out = append(out, k)
		buf = buf[8+padded:]
	}
	return out, nil
}

func elemSize(t byte) int {
	switch t {
	case 'b', 'B', 'c':
		return 1
	case 's', 'S':
		return 2
	case 'l', 'L', 'f', 'q', 'F':
		return 4
	case 'd', 'j', 'J', 'Q':
		return 8
	}
	return 0
}

func readNum(t byte, b []byte) float64 {
	be := binary.BigEndian
	switch t {
	case 'b':
		return float64(int8(b[0]))
	case 'B':
		return float64(b[0])
	case 's':
		return float64(int16(be.Uint16(b)))
	case 'S':
		return float64(be.Uint16(b))
	case 'l':
		return float64(int32(be.Uint32(b)))
	case 'L':
		return float64(be.Uint32(b))
	case 'f':
		return float64(math.Float32frombits(be.Uint32(b)))
	case 'd':
		return math.Float64frombits(be.Uint64(b))
	case 'j':
		return float64(int64(be.Uint64(b)))
	case 'J':
		return float64(be.Uint64(b))
	case 'q':
		return float64(int32(be.Uint32(b))) / 65536
	case 'Q':
		return float64(int64(be.Uint64(b))) / 4294967296
	}
	return math.NaN()
}

func (k *klv) numbers(typeStr string) [][]float64 {
	var types []byte
	if k.typ == '?' {
		types = []byte(typeStr)
	} else {
		es := elemSize(k.typ)
		if es == 0 || k.size%es != 0 {
			return nil
		}
		for i := 0; i < k.size/es; i++ {
			types = append(types, k.typ)
		}
	}
	rows := make([][]float64, 0, k.repeat)
	for r := 0; r < k.repeat; r++ {
		rec := k.data[r*k.size : (r+1)*k.size]
		row := make([]float64, 0, len(types))
		off := 0
		for _, t := range types {
			es := elemSize(t)
			if es == 0 || off+es > len(rec) {
				return rows
			}
			row = append(row, readNum(t, rec[off:off+es]))
			off += es
		}
		rows = append(rows, row)
	}
	return rows
}

func (k *klv) fourccs(typeStr string) []string {
	pos := -1
	off := 0
	for _, t := range []byte(typeStr) {
		if t == 'F' {
			pos = off
			break
		}
		off += elemSize(t)
	}
	if pos < 0 {
		return nil
	}
	out := make([]string, 0, k.repeat)
	for r := 0; r < k.repeat; r++ {
		rec := k.data[r*k.size : (r+1)*k.size]
		if pos+4 > len(rec) {
			break
		}
		out = append(out, string(rec[pos:pos+4]))
	}
	return out
}

func latin1(b []byte) string {
	rs := make([]rune, 0, len(b))
	for _, c := range b {
		rs = append(rs, rune(c))
	}
	return strings.TrimRight(string(rs), "\x00 ")
}

func (k *klv) str() string {
	return latin1(k.data)
}

var metaKeys = map[string]bool{
	"STNM": true, "SIUN": true, "UNIT": true, "SCAL": true, "TYPE": true,
	"TSMP": true, "STMP": true, "ORIN": true, "ORIO": true, "MTRX": true,
	"TMPC": true, "EMPT": true, "TICK": true, "TOCK": true,
	"GPSF": true, "GPSU": true, "GPSP": true, "GPSA": true,
}

type stream struct {
	device string
	key    string
	name   string
	units  []string
	rows   [][]float64
	tags   []string
	extra  map[string]string
}

func streamsOf(payload []byte) ([]stream, error) {
	top, err := parseKLV(payload)
	var out []stream
	for _, devc := range top {
		if devc.key != "DEVC" {
			continue
		}
		dev := ""
		for _, c := range devc.children {
			if c.key == "DVNM" {
				dev = c.str()
			}
		}
		for _, strm := range devc.children {
			if strm.key != "STRM" {
				continue
			}
			if s, ok := decodeStream(strm); ok {
				s.device = dev
				out = append(out, s)
			}
		}
	}
	return out, err
}

func decodeStream(strm *klv) (stream, bool) {
	s := stream{extra: map[string]string{}}
	var scal []float64
	typeStr := ""
	var data *klv
	for _, c := range strm.children {
		switch c.key {
		case "STNM":
			s.name = c.str()
		case "SIUN", "UNIT":
			s.units = splitUnits(c)
		case "SCAL":
			for _, r := range c.numbers("") {
				scal = append(scal, r...)
			}
		case "TYPE":
			typeStr = c.str()
		case "GPSF", "GPSP":
			if rows := c.numbers(""); len(rows) > 0 {
				s.extra[c.key] = fmt.Sprint(rows[0][0])
			}
		case "GPSU":
			s.extra[c.key] = c.str()
		}
		if !metaKeys[c.key] {
			data = c
		}
	}
	if data == nil {
		return s, false
	}
	s.key = data.key
	if data.typ == 'c' || data.typ == 'F' || data.typ == 'U' {
		s.extra["text"] = data.str()
		return s, true
	}
	s.rows = data.numbers(typeStr)
	if data.typ == '?' {
		s.tags = data.fourccs(typeStr)
	}
	for _, row := range s.rows {
		for i := range row {
			switch {
			case len(scal) == 1 && scal[0] != 0:
				row[i] /= scal[0]
			case i < len(scal) && scal[i] != 0:
				row[i] /= scal[i]
			}
		}
	}
	return s, true
}

func splitUnits(k *klv) []string {
	if k.size == 0 {
		return nil
	}
	var out []string
	for r := 0; r < k.repeat; r++ {
		out = append(out, latin1(k.data[r*k.size:(r+1)*k.size]))
	}
	return out
}
