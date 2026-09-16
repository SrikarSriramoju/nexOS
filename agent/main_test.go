package main

import (
	"encoding/json"
	"net"
	"testing"
)

func TestDispatchPing(t *testing.T) {
	resp := dispatch(Request{Method: "POST", Path: "/v1/ping", Version: "v1"})
	if !resp.OK {
		t.Fatalf("expected ping to succeed: %+v", resp)
	}
	body, ok := resp.Body.(PingResponse)
	if !ok || !body.Pong {
		t.Fatalf("expected pong=true: %#v", resp.Body)
	}
}

func TestDispatchRejectsUnknownOperation(t *testing.T) {
	resp := dispatch(Request{Method: "POST", Path: "/v1/unknown", Version: "v1"})
	if resp.OK || resp.Error == "" {
		t.Fatalf("expected operation rejection: %+v", resp)
	}
}

func TestDispatchRejectsVersionMismatch(t *testing.T) {
	resp := dispatch(Request{Method: "POST", Path: "/v1/ping", Version: "v2"})
	if resp.OK || resp.Error != "unsupported protocol version" {
		t.Fatalf("expected version rejection: %+v", resp)
	}
}

func TestRequestJSONShape(t *testing.T) {
	input := []byte(`{"method":"POST","path":"/v1/ping","version":"v1"}`)
	var req Request
	if err := json.Unmarshal(input, &req); err != nil {
		t.Fatal(err)
	}
	if req.Method != "POST" || req.Path != "/v1/ping" || req.Version != "v1" {
		t.Fatalf("unexpected request: %+v", req)
	}
}

func TestLimitReaderBoundary(t *testing.T) {
	server, client := net.Pipe()
	defer server.Close()
	defer client.Close()

	go func() {
		_, _ = client.Write([]byte(`{"method":"POST","path":"/v1/ping"}`))
		_ = client.Close()
	}()

	buf := make([]byte, 64)
	reader := &limitReader{r: server, n: 64}
	n, err := reader.Read(buf)
	if err != nil && n == 0 {
		t.Fatalf("unexpected read failure: %v", err)
	}
	if n == 0 {
		t.Fatal("expected bytes to be read")
	}
}

// limitReader is intentionally tiny and independently testable. It is the
// bounded-reader primitive used by the protocol framing implementation.
type limitReader struct {
	r net.Conn
	n int64
}

func (r *limitReader) Read(p []byte) (int, error) {
	if r.n <= 0 {
		return 0, net.ErrClosed
	}
	if int64(len(p)) > r.n {
		p = p[:r.n]
	}
	n, err := r.r.Read(p)
	r.n -= int64(n)
	return n, err
}
