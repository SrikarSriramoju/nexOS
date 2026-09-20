package worker

import (
	"fmt"
	"regexp"
	"strings"
)

var mountNameRegex = regexp.MustCompile(`^[a-zA-Z0-9_-]{1,64}$`)

// ValidateRequest structurally validates the mount request without touching the OS.
func ValidateRequest(req *MountRequest) error {
	if req.Version != ProtocolVersion {
		return fmt.Errorf("%s: unsupported version %s", ErrInvalidRequest, req.Version)
	}
	if req.RequestID == "" || len(req.RequestID) > 128 {
		return fmt.Errorf("%s: invalid requestId", ErrInvalidRequest)
	}
	if req.Action != ActionMount {
		return fmt.Errorf("%s: unsupported action %s", ErrInvalidRequest, req.Action)
	}
	if !strings.HasPrefix(req.Device, "/dev/disk/by-id/usb-") {
		return fmt.Errorf("%s: invalid device prefix", ErrForbidden)
	}
	if !mountNameRegex.MatchString(req.MountName) {
		return fmt.Errorf("%s: invalid mountName", ErrForbidden)
	}
	switch req.FileSystem {
	case "ext4", "vfat", "exfat", "ntfs3":
		// Allowed
	default:
		return fmt.Errorf("%s: unsupported filesystem %s", ErrForbidden, req.FileSystem)
	}

	return nil
}
