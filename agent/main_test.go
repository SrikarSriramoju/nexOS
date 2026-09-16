package main

import (
	"encoding/json"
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

func TestDispatchRequiresMethodAndPath(t *testing.T) {
	resp := dispatch(Request{Version: "v1"})
	if resp.OK || resp.Error != "method and path are required" {
		t.Fatalf("expected validation rejection: %+v", resp)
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
