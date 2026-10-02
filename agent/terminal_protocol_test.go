package main

import "testing"

func validTerminalOpen() terminalOpenRequest {
	return terminalOpenRequest{
		Version:   terminalProtocolVersion,
		RequestID: "terminal-1",
		UserID:    "admin",
		Role:      string(RoleAdmin),
		SourceIP:  "127.0.0.1",
		Type:      terminalOpenMessage,
		Cols:      terminalDefaultCols,
		Rows:      terminalDefaultRows,
	}
}

func TestValidateTerminalOpenRequest(t *testing.T) {
	tests := []struct {
		name string
		edit func(*terminalOpenRequest)
		want bool
	}{
		{name: "valid", want: true},
		{name: "wrong version", edit: func(r *terminalOpenRequest) { r.Version = "v2" }},
		{name: "missing request id", edit: func(r *terminalOpenRequest) { r.RequestID = "" }},
		{name: "missing user", edit: func(r *terminalOpenRequest) { r.UserID = "" }},
		{name: "operator denied", edit: func(r *terminalOpenRequest) { r.Role = string(RoleOperator) }},
		{name: "viewer denied", edit: func(r *terminalOpenRequest) { r.Role = string(RoleViewer) }},
		{name: "missing source ip", edit: func(r *terminalOpenRequest) { r.SourceIP = "" }},
		{name: "invalid source ip", edit: func(r *terminalOpenRequest) { r.SourceIP = "not-an-ip" }},
		{name: "wrong type", edit: func(r *terminalOpenRequest) { r.Type = terminalInputMessage }},
		{name: "zero cols", edit: func(r *terminalOpenRequest) { r.Cols = 0 }},
		{name: "too many cols", edit: func(r *terminalOpenRequest) { r.Cols = terminalMaxCols + 1 }},
		{name: "zero rows", edit: func(r *terminalOpenRequest) { r.Rows = 0 }},
		{name: "too many rows", edit: func(r *terminalOpenRequest) { r.Rows = terminalMaxRows + 1 }},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			req := validTerminalOpen()
			if tt.edit != nil {
				tt.edit(&req)
			}
			err := validateTerminalOpenRequest(req)
			if (err == nil) != tt.want {
				t.Fatalf("validateTerminalOpenRequest() error = %v, wantValid=%v", err, tt.want)
			}
		})
	}
}

func TestDecodeTerminalOpenRequestRejectsUnknownAndTrailingFields(t *testing.T) {
	if _, err := decodeTerminalOpenRequest([]byte(`{"version":"v1","requestId":"terminal-1","userId":"admin","role":"Admin","sourceIp":"127.0.0.1","type":"open","cols":80,"rows":24,"command":"sh"}`)); err == nil {
		t.Fatal("expected unknown field rejection")
	}
	if _, err := decodeTerminalOpenRequest([]byte(`{"version":"v1","requestId":"terminal-1","userId":"admin","role":"Admin","sourceIp":"127.0.0.1","type":"open","cols":80,"rows":24}{}`)); err == nil {
		t.Fatal("expected trailing JSON rejection")
	}
}

func TestDecodeTerminalOpenRequestAcceptsSingleObject(t *testing.T) {
	request, err := decodeTerminalOpenRequest([]byte(`{"version":"v1","requestId":"terminal-1","userId":"admin","role":"Admin","sourceIp":"127.0.0.1","type":"open","cols":80,"rows":24}`))
	if err != nil {
		t.Fatal(err)
	}
	if request.UserID != "admin" || request.Role != string(RoleAdmin) || request.SourceIP != "127.0.0.1" || request.Cols != 80 || request.Rows != 24 {
		t.Fatalf("decoded request = %#v", request)
	}
}
