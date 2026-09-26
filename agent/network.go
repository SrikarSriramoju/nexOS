package main

import (
	"context"
	"fmt"
	"net"
	"os"
)

const (
	ipCommand = "/usr/sbin/ip"
	dhcpCommand = "/sbin/dhclient"
)

func performNetworkConfigure(ctx context.Context, runner commandRunner, p networkConfigurePayload) (map[string]any, error) {
	if p.Interface == "lo" { return nil, &actionError{code: errForbidden, message: "loopback interface cannot be reconfigured"} }
	if _, err := os.Stat("/sys/class/net/" + p.Interface); err != nil { return nil, &actionError{code: errNotFound, message: "network interface was not found"} }

	switch p.Method {
	case "manual":
		if *p.Up { if err := runNetworkCommand(ctx, runner, "link", "set", "dev", p.Interface, "up"); err != nil { return nil, err } } else { if err := runNetworkCommand(ctx, runner, "link", "set", "dev", p.Interface, "down"); err != nil { return nil, err } }
	case "static":
		if err := validateIPv4CIDR(p.Address); err != nil { return nil, &actionError{code: errInvalidPayload, message: "address must be an IPv4 CIDR"} }
		if p.Gateway != "" { if err := validateIPv4(p.Gateway); err != nil { return nil, &actionError{code: errInvalidPayload, message: "gateway must be an IPv4 address"} } }
		if err := runNetworkCommand(ctx, runner, "addr", "replace", p.Address, "dev", p.Interface); err != nil { return nil, err }
		if p.Gateway != "" { if err := runNetworkCommand(ctx, runner, "route", "replace", "default", "via", p.Gateway, "dev", p.Interface); err != nil { return nil, err } }
		if p.Up == nil || *p.Up { if err := runNetworkCommand(ctx, runner, "link", "set", "dev", p.Interface, "up"); err != nil { return nil, err } } else { if err := runNetworkCommand(ctx, runner, "link", "set", "dev", p.Interface, "down"); err != nil { return nil, err } }
	case "dhcp":
		if err := runNetworkCommand(ctx, runner, "link", "set", "dev", p.Interface, "up"); err != nil { return nil, err }
		if err := runDHCPRelease(ctx, runner, p.Interface); err != nil { return nil, err }
		if err := runDHCPCommand(ctx, runner, p.Interface); err != nil { return nil, err }
	}
	return map[string]any{"interface": p.Interface, "method": p.Method, "configured": true}, nil
}

func runNetworkCommand(ctx context.Context, runner commandRunner, args ...string) error {
	if err := runner.Run(ctx, ipCommand, args...); err != nil {
		if ctx.Err() != nil { return &actionError{code: errTimeout, message: "network operation timed out"} }
		return &actionError{code: errOperationFailed, message: "network operation failed"}
	}
	return nil
}

func runDHCPRelease(ctx context.Context, runner commandRunner, iface string) error {
	if err := runner.Run(ctx, dhcpCommand, "-r", iface); err != nil {
		if ctx.Err() != nil { return &actionError{code: errTimeout, message: "DHCP release timed out"} }
		return &actionError{code: errOperationFailed, message: "DHCP release failed"}
	}
	return nil
}

func runDHCPCommand(ctx context.Context, runner commandRunner, iface string) error {
	if err := runner.Run(ctx, dhcpCommand, "-1", iface); err != nil {
		if ctx.Err() != nil { return &actionError{code: errTimeout, message: "DHCP operation timed out"} }
		return &actionError{code: errOperationFailed, message: "DHCP operation failed"}
	}
	return nil
}

func validateIPv4CIDR(value string) error {
	ip, network, err := net.ParseCIDR(value); if err != nil || ip == nil || ip.To4() == nil || network == nil { return fmt.Errorf("invalid IPv4 CIDR") }
	return nil
}
func validateIPv4(value string) error { ip := net.ParseIP(value); if ip == nil || ip.To4() == nil { return fmt.Errorf("invalid IPv4") }; return nil }
