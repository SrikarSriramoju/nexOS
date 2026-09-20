package worker

import (
	"encoding/json"
	"testing"
)

func TestMountRequest_JSON(t *testing.T) {
	data := []byte(`{
		"version": "v1",
		"requestId": "req-123",
		"action": "mount",
		"device": "/dev/disk/by-id/usb-123",
		"mountName": "physical-usb",
		"filesystem": "vfat"
	}`)

	var req MountRequest
	if err := json.Unmarshal(data, &req); err != nil {
		t.Fatalf("Failed to unmarshal JSON: %v", err)
	}

	if req.Version != ProtocolVersion {
		t.Errorf("Expected version %s, got %s", ProtocolVersion, req.Version)
	}
	if req.Action != ActionMount {
		t.Errorf("Expected action %s, got %s", ActionMount, req.Action)
	}
}

func TestMountResponse_JSON(t *testing.T) {
	errStr := ErrForbidden
	resp := MountResponse{
		Version:   ProtocolVersion,
		RequestID: "req-123",
		Status:    StatusFailure,
		Error:     &errStr,
	}

	data, err := json.Marshal(resp)
	if err != nil {
		t.Fatalf("Failed to marshal JSON: %v", err)
	}

	expected := `{"version":"v1","requestId":"req-123","status":"FAILURE","error":"FORBIDDEN"}`
	if string(data) != expected {
		t.Errorf("Expected %s, got %s", expected, string(data))
	}
}
