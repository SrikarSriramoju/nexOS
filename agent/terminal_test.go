package main

import (
	"bytes"
	"encoding/binary"
	"encoding/json"
	"net"
	"testing"
	"time"
)

func TestValidateTerminalOpen(t *testing.T) {
	base := terminalOpen{Version: "v1", RequestID: "r", UserID: "u", Role: string(RoleAdmin), Action: "terminal.open", Payload: terminalPayload{Cols: 80, Rows: 24}}
	if err := validateTerminalOpen(base); err != nil {
		t.Fatal(err)
	}
	for _, bad := range []terminalOpen{
		base,
		{Version: "v1", RequestID: "r", UserID: "u", Role: string(RoleOperator), Action: "terminal.open", Payload: terminalPayload{Cols: 80, Rows: 24}},
		{Version: "v1", RequestID: "r", UserID: "u", Role: string(RoleViewer), Action: "terminal.open", Payload: terminalPayload{Cols: 80, Rows: 24}},
		{Version: "v1", RequestID: "r", UserID: "u", Role: string(RoleAdmin), Action: "terminal.open", Payload: terminalPayload{Cols: 0, Rows: 24}},
	} {
		if bad == base {
			continue
		}
		if validateTerminalOpen(bad) == nil {
			t.Fatalf("accepted invalid request: %+v", bad)
		}
	}
}

func TestTerminalFrameRoundTripAndBounds(t *testing.T) {
	var b bytes.Buffer
	if err := writeTerminalFrame(&b, 1, []byte("input")); err != nil {
		t.Fatal(err)
	}
	typ, payload, err := readTerminalFrame(&b)
	if err != nil || typ != 1 || string(payload) != "input" {
		t.Fatalf("got type=%d payload=%q err=%v", typ, payload, err)
	}
	if err := writeTerminalFrame(&b, 1, make([]byte, terminalMaxFrame+1)); err == nil {
		t.Fatal("oversized frame accepted")
	}
}

func TestTerminalSessionLimit(t *testing.T) {
	m := newTerminalManager(terminalShell)
	for i := 0; i < 4; i++ {
		if !m.acquire("u") {
			t.Fatalf("session %d rejected", i)
		}
	}
	if m.acquire("u") {
		t.Fatal("fifth session accepted")
	}
	m.release("u", "s")
	if !m.acquire("u") {
		t.Fatal("slot was not released")
	}
}

func TestReadTerminalOpenUsesLengthFramingAndRejectsUnknownFields(t *testing.T) {
	request := terminalOpen{
		Version:   protocolVersion,
		RequestID: "request-1",
		UserID:    "admin",
		Role:      string(RoleAdmin),
		Action:    "terminal.open",
		Payload:   terminalPayload{Cols: 80, Rows: 24},
	}
	payload, err := json.Marshal(request)
	if err != nil {
		t.Fatal(err)
	}
	var framed bytes.Buffer
	var header [4]byte
	binary.BigEndian.PutUint32(header[:], uint32(len(payload)))
	framed.Write(header[:])
	framed.Write(payload)
	got, err := readTerminalOpen(&framed)
	if err != nil || got.RequestID != request.RequestID || got.Payload.Cols != 80 {
		t.Fatalf("readTerminalOpen() = %+v, err=%v", got, err)
	}

	bad := []byte(`{"version":"v1","requestId":"r","userId":"u","role":"Admin","action":"terminal.open","payload":{"cols":80,"rows":24},"extra":true}`)
	framed.Reset()
	binary.BigEndian.PutUint32(header[:], uint32(len(bad)))
	framed.Write(header[:])
	framed.Write(bad)
	if _, err := readTerminalOpen(&framed); err == nil {
		t.Fatal("unknown terminal request field was accepted")
	}
}

func TestTerminalIdleAndDimensionBoundsAreStable(t *testing.T) {
	if terminalIdle != 15*time.Minute {
		t.Fatalf("terminalIdle = %s, want 15m", terminalIdle)
	}
	if validateTerminalOpen(terminalOpen{
		Version: "v1", RequestID: "r", UserID: "u", Role: string(RoleAdmin), Action: "terminal.open",
		Payload: terminalPayload{Cols: 201, Rows: 24},
	}) == nil {
		t.Fatal("oversized terminal dimensions were accepted")
	}
}

func TestTerminalFrameHandlesPartialUnixStreamReads(t *testing.T) {
	a, b := net.Pipe()
	defer a.Close()
	defer b.Close()
	go func() {
		var h [5]byte
		h[0] = 1
		binary.BigEndian.PutUint32(h[1:], 5)
		for _, x := range append(h[:], []byte("hello")...) {
			_, _ = b.Write([]byte{x})
		}
	}()
	typ, payload, err := readTerminalFrame(a)
	if err != nil || typ != 1 || string(payload) != "hello" {
		t.Fatalf("partial frame: type=%d payload=%q err=%v", typ, payload, err)
	}
}

func TestTerminalDuplicateReservationDoesNotReleaseExistingOwner(t *testing.T) {
	m := newTerminalManager(terminalShell)
	if !m.reserve("u", "same") || m.reserve("u", "same") {
		t.Fatal("duplicate reservation accepted")
	}
	if m.byUser["u"] != 1 {
		t.Fatalf("duplicate changed quota: %d", m.byUser["u"])
	}
	m.release("u", "same")
	if m.byUser["u"] != 0 || len(m.sessions) != 0 {
		t.Fatalf("reservation not cleaned: %+v", m)
	}
}

type shortTerminalWriter struct {
	buffer bytes.Buffer
}

func (w *shortTerminalWriter) Write(data []byte) (int, error) {
	if len(data) > 1 {
		data = data[:1]
	}
	return w.buffer.Write(data)
}

func TestTerminalFrameWriterHandlesShortWrites(t *testing.T) {
	var writer shortTerminalWriter
	if err := writeTerminalFrame(&writer, 1, []byte("hello")); err != nil {
		t.Fatal(err)
	}
	typ, payload, err := readTerminalFrame(&writer.buffer)
	if err != nil || typ != 1 || string(payload) != "hello" {
		t.Fatalf("short write round trip: type=%d payload=%q err=%v", typ, payload, err)
	}
}
