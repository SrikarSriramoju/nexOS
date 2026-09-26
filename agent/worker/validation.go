package worker

import (
	"regexp"
	"strings"
)

var mountNameRegex = regexp.MustCompile(`^[a-zA-Z0-9._-]{1,64}$`)

func ValidateRequest(req *MountRequest) *ErrorCode {
	if len(req.Version) == 0 || len(req.Version) > 16 {
		return NewErrorCode(ErrInvalidRequest, "invalid version length")
	}
	if req.Version != ProtocolVersion {
		return NewErrorCode(ErrInvalidRequest, "unsupported version")
	}
	if len(req.RequestID) == 0 || len(req.RequestID) > 128 {
		return NewErrorCode(ErrInvalidRequest, "invalid requestId length")
	}
	if len(req.Action) == 0 || len(req.Action) > 32 {
		return NewErrorCode(ErrInvalidRequest, "invalid action length")
	}
	if req.Action != ActionMount {
		return NewErrorCode(ErrInvalidRequest, "unsupported action")
	}
	if len(req.Device) == 0 || len(req.Device) > 256 {
		return NewErrorCode(ErrInvalidRequest, "invalid device length")
	}
	if !strings.HasPrefix(req.Device, "/dev/disk/by-id/usb-") {
		return NewErrorCode(ErrForbidden, "invalid device prefix")
	}
	if len(req.MountName) == 0 || len(req.MountName) > 64 {
		return NewErrorCode(ErrInvalidRequest, "invalid mountName length")
	}
	if req.MountName == "." || req.MountName == ".." {
		return NewErrorCode(ErrForbidden, "invalid mountName")
	}
	if !mountNameRegex.MatchString(req.MountName) {
		return NewErrorCode(ErrForbidden, "invalid mountName")
	}
	if len(req.FileSystem) == 0 || len(req.FileSystem) > 16 {
		return NewErrorCode(ErrInvalidRequest, "invalid filesystem length")
	}
	switch req.FileSystem {
	case "ext4", "vfat", "exfat", "ntfs3":
		// Allowed
	default:
		return NewErrorCode(ErrForbidden, "unsupported filesystem")
	}

	return nil
}

func ValidateUnmountRequest(req *UnmountRequest) *ErrorCode {
	if len(req.Version) == 0 || len(req.Version) > 16 {
		return NewErrorCode(ErrInvalidRequest, "invalid version length")
	}
	if req.Version != ProtocolVersion {
		return NewErrorCode(ErrInvalidRequest, "unsupported version")
	}
	if len(req.RequestID) == 0 || len(req.RequestID) > 128 {
		return NewErrorCode(ErrInvalidRequest, "invalid requestId length")
	}
	if req.Action != ActionUnmount {
		return NewErrorCode(ErrInvalidRequest, "unsupported action")
	}
	if len(req.Device) == 0 || len(req.Device) > 256 || !strings.HasPrefix(req.Device, "/dev/disk/by-id/usb-") {
		return NewErrorCode(ErrForbidden, "invalid device prefix")
	}
	if len(req.MountName) == 0 || len(req.MountName) > 64 || req.MountName == "." || req.MountName == ".." || !mountNameRegex.MatchString(req.MountName) {
		return NewErrorCode(ErrForbidden, "invalid mountName")
	}
	switch req.FileSystem {
	case "ext4", "vfat", "exfat", "ntfs3":
		return nil
	default:
		return NewErrorCode(ErrForbidden, "unsupported filesystem")
	}
}
