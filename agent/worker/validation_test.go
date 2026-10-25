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

	tests := []struct {
		name     string
		modify   func(*MountRequest)
		wantCode string
	}{
		{"wrong_version", func(r *MountRequest) { r.Version = "v2" }, ErrInvalidRequest},
		{"empty_version", func(r *MountRequest) { r.Version = "" }, ErrInvalidRequest},
		{"oversized_version", func(r *MountRequest) { r.Version = strings.Repeat("v", 17) }, ErrInvalidRequest},
		{"empty_request_id", func(r *MountRequest) { r.RequestID = "" }, ErrInvalidRequest},
		{"oversized_request_id", func(r *MountRequest) { r.RequestID = strings.Repeat("r", 129) }, ErrInvalidRequest},
		{"wrong_action", func(r *MountRequest) { r.Action = "umount" }, ErrInvalidRequest},
		{"oversized_action", func(r *MountRequest) { r.Action = strings.Repeat("a", 33) }, ErrInvalidRequest},
		{"empty_device", func(r *MountRequest) { r.Device = "" }, ErrInvalidRequest},
		{"invalid_device_prefix", func(r *MountRequest) { r.Device = "/dev/sda1" }, ErrForbidden},
		{"oversized_device", func(r *MountRequest) { r.Device = "/dev/disk/by-id/usb-" + strings.Repeat("d", 237) }, ErrInvalidRequest},
		{"empty_mount_name", func(r *MountRequest) { r.MountName = "" }, ErrInvalidRequest},
		{"invalid_mount_name_dot", func(r *MountRequest) { r.MountName = "." }, ErrForbidden},
		{"invalid_mount_name_dotdot", func(r *MountRequest) { r.MountName = ".." }, ErrForbidden},
		{"invalid_mount_name_slash", func(r *MountRequest) { r.MountName = "usb/1" }, ErrForbidden},
		{"oversized_mount_name", func(r *MountRequest) { r.MountName = strings.Repeat("m", 65) }, ErrInvalidRequest},
		{"empty_filesystem", func(r *MountRequest) { r.FileSystem = "" }, ErrInvalidRequest},
		{"oversized_filesystem", func(r *MountRequest) { r.FileSystem = strings.Repeat("f", 17) }, ErrInvalidRequest},
		{"unsupported_filesystem", func(r *MountRequest) { r.FileSystem = "xfs" }, ErrForbidden},
	}

	for _, tc := range tests {
		t.Run(tc.name, func(t *testing.T) {
			req := *validReq
			tc.modify(&req)
			err := ValidateRequest(&req)
			if err == nil {
				t.Fatalf("Expected error, got nil")
			}
			if err.Code != tc.wantCode {
				t.Errorf("Expected code %s, got %s", tc.wantCode, err.Code)
			}
		})
	}

	for _, mountName := range []string{"usb.v1", "usb._stage-4"} {
		t.Run("valid_mount_name_"+mountName, func(t *testing.T) {
			req := *validReq
			req.MountName = mountName
			if err := ValidateRequest(&req); err != nil {
				t.Errorf("Expected mountName %q to pass, got: %v", mountName, err)
			}
		})
	}
}

func TestValidateDeviceRejectsControlCharactersForMountAndUnmount(t *testing.T) {
	for _, tc := range []struct {
		name string
		char string
	}{
		{name: "nul", char: "\x00"},
		{name: "carriage-return", char: "\r"},
		{name: "line-feed", char: "\n"},
		{name: "tab", char: "\t"},
		{name: "control", char: "\x1f"},
		{name: "delete", char: "\x7f"},
	} {
		t.Run(tc.name, func(t *testing.T) {
			device := "/dev/disk/by-id/usb-" + tc.char + "device"
			mountErr := ValidateRequest(&MountRequest{
				Version:    ProtocolVersion,
				RequestID:  "req-control",
				Action:     ActionMount,
				Device:     device,
				MountName:  "usb1",
				FileSystem: "vfat",
			})
			if mountErr == nil || mountErr.Code != ErrForbidden {
				t.Fatalf("mount validation error=%v, want FORBIDDEN", mountErr)
			}

			unmountErr := ValidateUnmountRequest(&UnmountRequest{
				Version:    ProtocolVersion,
				RequestID:  "req-control",
				Action:     ActionUnmount,
				Device:     device,
				MountName:  "usb1",
				FileSystem: "vfat",
			})
			if unmountErr == nil || unmountErr.Code != ErrForbidden {
				t.Fatalf("unmount validation error=%v, want FORBIDDEN", unmountErr)
			}
		})
	}
}
