package worker

import (
	"strings"
	"testing"
)

func TestValidateRequest(t *testing.T) {
	validReq := &MountRequest{
		Version:    ProtocolVersion,
		RequestID:  "req-123",
		Action:     ActionMount,
		Device:     "/dev/disk/by-id/usb-123",
		MountName:  "physical-usb",
		FileSystem: "vfat",
	}

	if err := ValidateRequest(validReq); err != nil {
		t.Errorf("Expected valid request to pass, got: %v", err)
	}

	invalidPrefix := *validReq
	invalidPrefix.Device = "/dev/sda1"
	if err := ValidateRequest(&invalidPrefix); err == nil || !strings.Contains(err.Error(), ErrForbidden) {
		t.Errorf("Expected invalid device prefix to fail with FORBIDDEN")
	}

	invalidName := *validReq
	invalidName.MountName = "../etc"
	if err := ValidateRequest(&invalidName); err == nil || !strings.Contains(err.Error(), ErrForbidden) {
		t.Errorf("Expected invalid mountName to fail with FORBIDDEN")
	}
}
