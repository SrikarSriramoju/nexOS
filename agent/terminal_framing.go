package main

import (
	"encoding/binary"
	"encoding/json"
	"fmt"
	"io"
)

const (
	terminalFrameOpen byte = iota + 1
	terminalFrameInput
	terminalFrameOutput
	terminalFrameResize
	terminalFrameClose
	terminalFrameError

	terminalMaxFramePayload = 64 * 1024
	terminalFrameHeaderSize = 5
)

func writeTerminalFrame(w io.Writer, kind byte, payload []byte) error {
	if kind == 0 {
		return fmt.Errorf("terminal frame type is required")
	}
	if len(payload) > terminalMaxFramePayload {
		return fmt.Errorf("terminal frame payload exceeds limit")
	}

	header := [terminalFrameHeaderSize]byte{kind}
	binary.BigEndian.PutUint32(header[1:], uint32(len(payload)))
	if _, err := w.Write(header[:]); err != nil {
		return fmt.Errorf("write terminal frame header: %w", err)
	}
	if len(payload) == 0 {
		return nil
	}
	if _, err := w.Write(payload); err != nil {
		return fmt.Errorf("write terminal frame payload: %w", err)
	}
	return nil
}

func readTerminalFrame(r io.Reader) (byte, []byte, error) {
	var header [terminalFrameHeaderSize]byte
	if _, err := io.ReadFull(r, header[:]); err != nil {
		return 0, nil, err
	}
	kind := header[0]
	if kind == 0 {
		return 0, nil, fmt.Errorf("invalid terminal frame type")
	}
	length := binary.BigEndian.Uint32(header[1:])
	if length > terminalMaxFramePayload {
		return 0, nil, fmt.Errorf("terminal frame payload exceeds limit")
	}
	payload := make([]byte, int(length))
	if length == 0 {
		return kind, payload, nil
	}
	if _, err := io.ReadFull(r, payload); err != nil {
		return 0, nil, fmt.Errorf("read terminal frame payload: %w", err)
	}
	return kind, payload, nil
}

func encodeTerminalFrame(frame terminalFrame) ([]byte, error) {
	if frame.Version != terminalProtocolVersion {
		return nil, fmt.Errorf("unsupported terminal protocol version")
	}
	return json.Marshal(frame)
}

func decodeTerminalFrame(data []byte) (terminalFrame, error) {
	var frame terminalFrame
	decoder := json.NewDecoder(bytesReader(data))
	decoder.DisallowUnknownFields()
	if err := decoder.Decode(&frame); err != nil {
		return terminalFrame{}, fmt.Errorf("invalid terminal control frame")
	}
	var extra any
	if err := decoder.Decode(&extra); err != io.EOF {
		return terminalFrame{}, fmt.Errorf("terminal control frame must contain exactly one JSON object")
	}
	if frame.Version != terminalProtocolVersion || frame.Type == "" {
		return terminalFrame{}, fmt.Errorf("invalid terminal control frame")
	}
	return frame, nil
}

func bytesReader(data []byte) io.Reader {
	return &byteReader{data: data}
}

type byteReader struct {
	data []byte
	pos  int
}

func (r *byteReader) Read(p []byte) (int, error) {
	if r.pos >= len(r.data) {
		return 0, io.EOF
	}
	n := copy(p, r.data[r.pos:])
	r.pos += n
	return n, nil
}
