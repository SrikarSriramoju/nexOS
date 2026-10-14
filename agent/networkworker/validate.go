package networkworker

import (
	"fmt"
	"net"
	"os"
)

func ValidateRequest(req *Request) error {
	if req.Version != ProtocolVersion || req.RequestID == "" || req.Action != ActionConfigure {
		return fmt.Errorf("INVALID_REQUEST")
	}
	if req.Interface == "" || len(req.Interface) > 15 || req.Interface == "." || req.Interface == ".." {
		return fmt.Errorf("INVALID_PAYLOAD")
	}
	for i := 0; i < len(req.Interface); i++ {
		c := req.Interface[i]
		if !((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-') {
			return fmt.Errorf("INVALID_PAYLOAD")
		}
	}
	if req.Interface == "lo" {
		return fmt.Errorf("FORBIDDEN")
	}
	if _, err := os.Stat("/sys/class/net/" + req.Interface); err != nil {
		return fmt.Errorf("NOT_FOUND")
	}
	if req.Method != "manual" && req.Method != "static" && req.Method != "dhcp" {
		return fmt.Errorf("FORBIDDEN")
	}
	if req.Method == "static" {
		if req.Address == "" {
			return fmt.Errorf("INVALID_PAYLOAD")
		}
		ip, _, err := net.ParseCIDR(req.Address)
		if err != nil || ip.To4() == nil {
			return fmt.Errorf("INVALID_PAYLOAD")
		}
		if req.Gateway != "" {
			if ip := net.ParseIP(req.Gateway); ip == nil || ip.To4() == nil {
				return fmt.Errorf("INVALID_PAYLOAD")
			}
		}
	} else if req.Address != "" || req.Gateway != "" {
		return fmt.Errorf("INVALID_PAYLOAD")
	}
	if req.Method == "manual" && req.Up == nil {
		return fmt.Errorf("INVALID_PAYLOAD")
	}
	return nil
}
