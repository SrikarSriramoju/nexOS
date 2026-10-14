package main

import "testing"

func TestNetworkWorkerProtocolConstants(t *testing.T) {
	if networkWorkerProtocolVersion != "v1" {
		t.Fatal("unexpected protocol version")
	}
	if networkWorkerActionConfigure != "network.configure" {
		t.Fatal("unexpected action")
	}
	if networkWorkerSocketPath != "/run/nexos-network-proxy.sock" {
		t.Fatal("unexpected proxy socket")
	}
}

func TestNormalizeWorkerErrorCodeIncludesInvalidPayload(t *testing.T) {
	if got := normalizeWorkerErrorCode("INVALID_PAYLOAD"); got != errInvalidPayload {
		t.Fatalf("normalizeWorkerErrorCode(INVALID_PAYLOAD) = %q, want %q", got, errInvalidPayload)
	}
}
