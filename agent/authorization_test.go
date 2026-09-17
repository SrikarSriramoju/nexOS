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
		Action:    "unknown.action",
	})
	if err != nil {
		t.Fatalf("unexpected authorization error for unknown action: %v", err)
	}
}

func TestAuthorizeServiceRestartRequiresRole(t *testing.T) {
	err := authorizeAction(Request{
		Version:   protocolVersion,
		RequestID: "req-1",
		UserID:    "admin",
		Action:    actionServiceRestart,
	})
	if err == nil {
		t.Fatal("expected service restart without role to be rejected")
	}
	if authErr, ok := err.(*authorizationError); !ok || authErr.Code() != errUnauthorized {
		t.Fatalf("expected UNAUTHORIZED, got %v", err)
	}
}

func TestAuthorizeServiceRestartViewerForbidden(t *testing.T) {
	err := authorizeAction(Request{
		Version:   protocolVersion,
		RequestID: "req-1",
		UserID:    "viewer",
		Role:      string(RoleViewer),
		Action:    actionServiceRestart,
	})
	if err == nil {
		t.Fatal("expected viewer service restart to be forbidden")
	}
	if authErr, ok := err.(*authorizationError); !ok || authErr.Code() != errForbidden {
		t.Fatalf("expected FORBIDDEN, got %v", err)
	}
}

func TestAuthorizeServiceRestartAdminAllowed(t *testing.T) {
	err := authorizeAction(Request{
		Version:   protocolVersion,
		RequestID: "req-1",
		UserID:    "admin",
		Role:      string(RoleAdmin),
		Action:    actionServiceRestart,
	})
	if err != nil {
		t.Fatalf("expected admin service restart authorization: %v", err)
	}
}

func TestAuthorizeServiceRestartOperatorAllowed(t *testing.T) {
	err := authorizeAction(Request{
		Version:   protocolVersion,
		RequestID: "req-1",
		UserID:    "operator",
		Role:      string(RoleOperator),
		Action:    actionServiceRestart,
	})
	if err != nil {
		t.Fatalf("expected operator service restart authorization: %v", err)
	}
}

func TestAuthorizeServiceRestartInvalidRoleRejected(t *testing.T) {
	err := authorizeAction(Request{
		Version:   protocolVersion,
		RequestID: "req-1",
		UserID:    "user",
		Role:      "SuperUser",
		Action:    actionServiceRestart,
	})
	if err == nil {
		t.Fatal("expected invalid role to be rejected")
	}
	if authErr, ok := err.(*authorizationError); !ok || authErr.Code() != errUnauthorized {
		t.Fatalf("expected UNAUTHORIZED, got %v", err)
	}
}
