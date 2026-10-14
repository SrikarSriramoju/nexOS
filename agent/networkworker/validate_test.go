package networkworker

import "testing"

func TestValidateRequestRejectsUnsafePayloads(t *testing.T) {
	tests := []Request{
		{Version: "v1", RequestID: "1", Action: "network.configure", Interface: "eth0;reboot", Method: "dhcp"},
		{Version: "v1", RequestID: "2", Action: "network.configure", Interface: "lo", Method: "manual", Up: boolPtr(true)},
		{Version: "v1", RequestID: "3", Action: "network.configure", Interface: "eth0", Method: "manual"},
		{Version: "v1", RequestID: "4", Action: "network.configure", Interface: "eth0", Method: "dhcp", Address: "10.0.0.2/24"},
		{Version: "v1", RequestID: "5", Action: "network.configure", Interface: "eth0", Method: "static"},
		{Version: "v1", RequestID: "6", Action: "wrong.action", Interface: "eth0", Method: "dhcp"},
	}
	for _, req := range tests {
		if err := ValidateRequest(&req); err == nil {
			t.Fatalf("expected rejection for %+v", req)
		}
	}
}

func boolPtr(v bool) *bool { return &v }
