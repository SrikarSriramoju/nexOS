package main

import (
	"bytes"
	"encoding/binary"
	"io"
	"testing"
)

func TestTerminalFrameRoundTrip(t *testing.T) {
	cases := []struct {
		name    string
		kind    byte
		payload []byte
	}{
		{name: "open", kind: terminalFrameOpen, payload: []byte(`{"version":"v1","type":"open"}`)},
		{name: "input", kind: terminalFrameInput, payload: []byte("pwd\n")},
		{name: "output", kind: terminalFrameOutput, payload: []byte("nexos-shell$ ")},
		{name: "resize", kind: terminalFrameResize, payload: []byte(`{"version":"v1","type":"resize","cols":120,"rows":40}`)},
		{name: "close", kind: terminalFrameClose, payload: nil},
		{name: "error", kind: terminalFrameError, payload: []byte(`{"version":"v1","type":"error","error":"terminal unavailable"}`)},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			var buf bytes.Buffer
			if err := writeTerminalFrame(&buf, tc.kind, tc.payload); err != nil {
				t.Fatalf("writeTerminalFrame() error = %v", err)
			}
			kind, payload, err := readTerminalFrame(&buf)
			if err != nil {
				t.Fatalf("readTerminalFrame() error = %v", err)
			}
			if kind != tc.kind {
				t.Fatalf("kind = %d, want %d", kind, tc.kind)
			}
			if !bytes.Equal(payload, tc.payload) {
				t.Fatalf("payload = %q, want %q", payload, tc.payload)
			}
		})
	}
}

func TestTerminalFrameReadHandlesPartialReads(t *testing.T) {
	var encoded bytes.Buffer
	payload := []byte("partial terminal output")
	if err := writeTerminalFrame(&encoded, terminalFrameOutput, payload); err != nil {
		t.Fatalf("writeTerminalFrame() error = %v", err)
	}

	reader := &oneByteReader{reader: bytes.NewReader(encoded.Bytes())}
	kind, got, err := readTerminalFrame(reader)
	if err != nil {
		t.Fatalf("readTerminalFrame() error = %v", err)
	}
	if kind != terminalFrameOutput || !bytes.Equal(got, payload) {
		t.Fatalf("got kind=%d payload=%q", kind, got)
	}
}

type oneByteReader struct {
	reader io.Reader
}

func (r *oneByteReader) Read(p []byte) (int, error) {
	if len(p) == 0 {
		return 0, nil
	}
	return r.reader.Read(p[:1])
}

func TestTerminalFrameRejectsInvalidOrOversizedFrames(t *testing.T) {
	t.Run("zero type", func(t *testing.T) {
		var buf bytes.Buffer
		if err := writeTerminalFrame(&buf, 0, nil); err == nil {
			t.Fatal("expected zero frame type to be rejected")
		}
	})

	t.Run("oversized write", func(t *testing.T) {
		payload := bytes.Repeat([]byte{'x'}, terminalMaxFramePayload+1)
		var buf bytes.Buffer
		if err := writeTerminalFrame(&buf, terminalFrameInput, payload); err == nil {
			t.Fatal("expected oversized payload to be rejected")
		}
	})

	t.Run("oversized read", func(t *testing.T) {
		var buf bytes.Buffer
		buf.WriteByte(terminalFrameInput)
		var length [4]byte
		binary.BigEndian.PutUint32(length[:], uint32(terminalMaxFramePayload+1))
		buf.Write(length[:])
		if _, _, err := readTerminalFrame(&buf); err == nil {
			t.Fatal("expected oversized frame to be rejected")
		}
	})
}

func TestDecodeTerminalFrameRejectsTrailingDataAndUnknownFields(t *testing.T) {
	valid := `{"version":"v1","type":"resize","cols":120,"rows":40}`
	if _, err := decodeTerminalFrame([]byte(valid + valid)); err == nil {
		t.Fatal("expected trailing JSON to be rejected")
	}
	if _, err := decodeTerminalFrame([]byte(`{"version":"v1","type":"close","unexpected":true}`)); err == nil {
		t.Fatal("expected unknown field to be rejected")
	}
}

func TestDecodeTerminalFrameRejectsWrongVersionAndMissingType(t *testing.T) {
	if _, err := decodeTerminalFrame([]byte(`{"version":"v2","type":"close"}`)); err == nil {
		t.Fatal("expected wrong version to be rejected")
	}
	if _, err := decodeTerminalFrame([]byte(`{"version":"v1"}`)); err == nil {
		t.Fatal("expected missing type to be rejected")
	}
}
