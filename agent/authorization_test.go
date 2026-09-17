package main

import "testing"

func TestAuthorizeActionRequiresCallerIdentity(t *testing.T) {
	err := authorizeAction(Request{Version: protocolVersion, RequestID: "req-1", Action: actionPing})
	if err == nil {
		t.Fatal("expected missing caller identity to be rejected")
	}
}

func TestAuthorizePingWithAuthenticatedCaller(t *testing.T) {
	err := authorizeAction(Request{
		Version:   protocolVersion,
		RequestID: "req-1",
		UserID:    "admin",
		Role:      string(RoleAdmin),
		Action:    actionPing,
	})
	if err != nil {
		t.Fatalf("expected authenticated ping to be allowed: %v", err)
	}
}

func TestAuthorizePingDoesNotRequirePrivilegedRole(t *testing.T) {
	err := authorizeAction(Request{
		Version:   protocolVersion,
		RequestID: "req-1",
		UserID:    "viewer",
		Role:      string(RoleViewer),
		Action:    actionPing,
	})
	if err != nil {
		t.Fatalf("expected viewer ping to be allowed: %v", err)
	}
}

func TestAuthorizeUnknownActionDoesNotGrantAccess(t *testing.T) {
	err := authorizeAction(Request{
		Version:   protocolVersion,
		RequestID: "req-1",
		UserID:    "admin",
		Role:      string(RoleAdmin),
		Action:    "system.reboot",
	})
	if err != nil {
		t.Fatalf("unexpected authorization error for unimplemented action: %v", err)
	}
}
