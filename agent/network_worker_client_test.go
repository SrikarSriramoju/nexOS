package main

import "testing"

func TestNetworkWorkerProtocolConstants(t *testing.T) {
	if networkWorkerProtocolVersion != "v1" { t.Fatal("unexpected protocol version") }
	if networkWorkerActionConfigure != "network.configure" { t.Fatal("unexpected action") }
	if networkWorkerSocketPath != "/run/nexos-network-proxy.sock" { t.Fatal("unexpected proxy socket") }
}
