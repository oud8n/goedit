package main

import (
	"encoding/binary"
	"flag"
	"fmt"
	"io"
	"math"
	"os"
	"sort"
	"strings"
)

func main() {
	csvKey := flag.String("csv", "", "вывести значения датчика с этим ключом (ACCL, GYRO, GPS5...) в CSV")
	flag.Parse()
	if flag.NArg() != 1 {
		fmt.Fprintln(os.Stderr, "использование: gpmfdump [-csv KEY] file.mp4")
		os.Exit(2)
	}
	if err := run(flag.Arg(0), *csvKey); err != nil {
		fmt.Fprintln(os.Stderr, "ошибка:", err)
		os.Exit(1)
	}
}

func run(path, csvKey string) error {
	f, err := os.Open(path)
	if err != nil {
		return err
	}
	defer f.Close()
	st, err := f.Stat()
	if err != nil {
		return err
	}

	track, udta, err := findGPMF(f, st.Size())
	if err != nil {
		return err
	}

	if csvKey != "" {
		return dumpCSV(f, track, csvKey)
	}
	return summary(f, track, udta)
}

func eachStream(r io.ReaderAt, t *gpmfTrack, fn func(s sample, st stream)) error {
	for _, smp := range t.samples {
		buf := make([]byte, smp.size)
		if _, err := r.ReadAt(buf, smp.offset); err != nil {
			return err
		}
		streams, err := streamsOf(buf)
		if err != nil {
			fmt.Fprintf(os.Stderr, "предупреждение (%.1fs): %v\n", smp.time, err)
		}
		for _, st := range streams {
			fn(smp, st)
		}
	}
	return nil
}

type agg struct {
	device, key, name string
	units             []string
	rows              int
	min, max, sum     []float64
	first             []float64
	extra             map[string]string
	tagMax            map[string]float64
}

func summary(r io.ReaderAt, t *gpmfTrack, udta []box) error {
	fmt.Printf("Дорожка GPMF: %d кусков, %.1f с\n\n", len(t.samples), t.duration)

	byKey := map[string]*agg{}
	var order []string
	err := eachStream(r, t, func(_ sample, s stream) {
		id := s.device + "/" + s.key
		a, ok := byKey[id]
		if !ok {
			a = &agg{device: s.device, key: s.key, name: s.name, units: s.units, extra: map[string]string{}, tagMax: map[string]float64{}}
			byKey[id] = a
			order = append(order, id)
		}
		for k, v := range s.extra {
			a.extra[k] = v
		}
		for i, tag := range s.tags {
			if i >= len(s.rows) {
				break
			}
			for _, v := range s.rows[i] {
				if !math.IsNaN(v) {
					a.tagMax[tag] = math.Max(a.tagMax[tag], v)
					break
				}
			}
		}
		for _, row := range s.rows {
			if a.first == nil {
				a.first = append([]float64(nil), row...)
				a.min = append([]float64(nil), row...)
				a.max = append([]float64(nil), row...)
				a.sum = make([]float64, len(row))
			}
			for i, v := range row {
				if i >= len(a.sum) {
					break
				}
				a.min[i] = math.Min(a.min[i], v)
				a.max[i] = math.Max(a.max[i], v)
				a.sum[i] += v
			}
			a.rows++
		}
	})
	if err != nil {
		return err
	}

	sort.SliceStable(order, func(i, j int) bool { return byKey[order[i]].rows > byKey[order[j]].rows })
	for _, id := range order {
		a := byKey[id]
		fmt.Printf("%-4s  %s", a.key, a.name)
		if a.device != "" {
			fmt.Printf("  [%s]", a.device)
		}
		fmt.Println()
		if a.rows > 0 {
			fmt.Printf("      %d значений, ~%.0f Гц, столбцов: %d", a.rows, float64(a.rows)/t.duration, len(a.first))
			if len(a.units) > 0 {
				fmt.Printf(", единицы: %s", strings.Join(a.units, " "))
			}
			fmt.Println()
			fmt.Printf("      min %s\n      max %s\n      avg %s\n", fmtRow(a.min), fmtRow(a.max), fmtRow(avg(a.sum, a.rows)))
		}
		for k, v := range a.extra {
			fmt.Printf("      %s = %s\n", k, v)
		}
		if len(a.tagMax) > 0 {
			tags := make([]string, 0, len(a.tagMax))
			for k := range a.tagMax {
				tags = append(tags, k)
			}
			sort.Slice(tags, func(i, j int) bool { return a.tagMax[tags[i]] > a.tagMax[tags[j]] })
			fmt.Print("      метки (макс):")
			for _, k := range tags {
				fmt.Printf(" %s=%.2f", k, a.tagMax[k])
			}
			fmt.Println()
		}
	}

	fmt.Print("\nБоксы в moov/udta: ")
	var names []string
	for _, b := range udta {
		names = append(names, b.typ)
	}
	fmt.Println(strings.Join(names, " "))
	if hmmt, ok := find(udta, "HMMT"); ok {
		p, err := readPayload(r, hmmt)
		if err == nil && len(p) >= 4 {
			n := int(binary.BigEndian.Uint32(p[0:4]))
			fmt.Printf("HiLight-метки (HMMT): %d", n)
			for i := 0; i < n && 4+4*(i+1) <= len(p); i++ {
				fmt.Printf("  %.2fs", float64(binary.BigEndian.Uint32(p[4+4*i:]))/1000)
			}
			fmt.Println()
		}
	}
	return nil
}

func dumpCSV(r io.ReaderAt, t *gpmfTrack, key string) error {
	header := false
	return eachStream(r, t, func(smp sample, s stream) {
		if s.key != key || len(s.rows) == 0 {
			return
		}
		if !header {
			cols := []string{"time_s"}
			for i := range s.rows[0] {
				name := fmt.Sprintf("c%d", i)
				if i < len(s.units) && len(s.units) == len(s.rows[0]) {
					name += "_" + s.units[i]
				}
				cols = append(cols, name)
			}
			fmt.Println(strings.Join(cols, ","))
			header = true
		}

		step := smp.dur / float64(len(s.rows))
		for i, row := range s.rows {
			parts := []string{fmt.Sprintf("%.4f", smp.time+float64(i)*step)}
			for _, v := range row {
				parts = append(parts, fmt.Sprintf("%.5g", v))
			}
			fmt.Println(strings.Join(parts, ","))
		}
	})
}

func avg(sum []float64, n int) []float64 {
	out := make([]float64, len(sum))
	for i, s := range sum {
		out[i] = s / float64(n)
	}
	return out
}

func fmtRow(row []float64) string {
	parts := make([]string, len(row))
	for i, v := range row {
		parts[i] = fmt.Sprintf("%9.4g", v)
	}
	return strings.Join(parts, " ")
}
