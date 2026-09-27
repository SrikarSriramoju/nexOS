package main

import "testing"

func TestAuthorizeActionRequiresCallerIdentity(t *testing.T) {
	err := authorizeAction(Request{Version: protocolVersion, RequestID: "req-1", Action: actionPing})
	if err == nil {
		t.Fatal("expected missing caller identity to be rejected")
	}
}

func TestAuthorizePingWithAuthenticatedCaller(t *testing.T) {
	err := authorizeAction(Request{Version: protocolVersion, RequestID: "req-1", UserID: "admin", Role: string(RoleAdmin), Action: actionPing})
	if err != nil {
		t.Fatalf("expected authenticated ping to be allowed: %v", err)
	}
}

func TestAuthorizePingDoesNotRequirePrivilegedRole(t *testing.T) {
	err := authorizeAction(Request{Version: protocolVersion, RequestID: "req-1", UserID: "viewer", Role: string(RoleViewer), Action: actionPing})
	if err != nil {
		t.Fatalf("expected viewer ping to be allowed: %v", err)
	}
}

func TestAuthorizeUnknownActionDoesNotGrantAccess(t *testing.T) {
	err := authorizeActionWithPeer(Request{Version: protocolVersion, RequestID: "req-1", UserID: "admin", Role: string(RoleAdmin), Action: "unknown.action"}, PeerCredentials{UID: 1000}, 1000)
	if err != nil {
		t.Fatalf("unexpected authorization error for unknown action: %v", err)
	}
}

func TestAuthorizeServiceRestartRequiresRole(t *testing.T) {
	err := authorizeAction(Request{Version: protocolVersion, RequestID: "req-1", UserID: "admin", Action: actionServiceRestart})
	if err == nil {
		t.Fatal("expected service restart without role to be rejected")
	}
	if authErr, ok := err.(*authorizationError); !ok || authErr.Code() != errUnauthorized {
		t.Fatalf("expected UNAUTHORIZED, got %v", err)
	}
}

func TestAuthorizeServiceRestartViewerForbidden(t *testing.T) {
	err := authorizeAction(Request{Version: protocolVersion, RequestID: "req-1", UserID: "viewer", Role: string(RoleViewer), Action: actionServiceRestart})
	if err == nil {
		t.Fatal("expected viewer service restart to be forbidden")
	}
	if authErr, ok := err.(*authorizationError); !ok || authErr.Code() != errForbidden {
		t.Fatalf("expected FORBIDDEN, got %v", err)
	}
}

func TestAuthorizeServiceRestartAdminAllowedWithTrustedPeer(t *testing.T) {
	err := authorizeActionWithPeer(Request{Version: protocolVersion, RequestID: "req-1", UserID: "admin", Role: string(RoleAdmin), Action: actionServiceRestart}, PeerCredentials{UID: 1000}, 1000)
	if err != nil {
		t.Fatalf("expected admin service restart authorization: %v", err)
	}
}

func TestAuthorizeServiceRestartOperatorAllowedWithTrustedPeer(t *testing.T) {
	err := authorizeActionWithPeer(Request{Version: protocolVersion, RequestID: "req-1", UserID: "operator", Role: string(RoleOperator), Action: actionServiceRestart}, PeerCredentials{UID: 1000}, 1000)
	if err != nil {
		t.Fatalf("expected operator service restart authorization: %v", err)
	}
}

func TestAuthorizeServiceRestartRejectsUntrustedPeer(t *testing.T) {
	err := authorizeActionWithPeer(Request{Version: protocolVersion, RequestID: "req-1", UserID: "admin", Role: string(RoleAdmin), Action: actionServiceRestart}, PeerCredentials{UID: 2000}, 1000)
	if err == nil {
		t.Fatal("expected untrusted peer to be rejected")
	}
	if authErr, ok := err.(*authorizationError); !ok || authErr.Code() != errForbidden {
		t.Fatalf("expected FORBIDDEN, got %v", err)
	}
}

func TestAuthorizeServiceRestartFailsClosedWhenPeerUIDNotConfigured(t *testing.T) {
	err := authorizeActionWithPeer(Request{Version: protocolVersion, RequestID: "req-1", UserID: "admin", Role: string(RoleAdmin), Action: actionServiceRestart}, PeerCredentials{UID: 1000}, 0)
	if err == nil {
		t.Fatal("expected missing trusted peer configuration to fail closed")
	}
	if authErr, ok := err.(*authorizationError); !ok || authErr.Code() != errForbidden {
		t.Fatalf("expected FORBIDDEN, got %v", err)
	}
}

func TestAuthorizeServiceRestartInvalidRoleRejected(t *testing.T) {
	err := authorizeAction(Request{Version: protocolVersion, RequestID: "req-1", UserID: "user", Role: "SuperUser", Action: actionServiceRestart})
	if err == nil {
		t.Fatal("expected invalid role to be rejected")
	}
	if authErr, ok := err.(*authorizationError); !ok || authErr.Code() != errUnauthorized {
		t.Fatalf("expected UNAUTHORIZED, got %v", err)
	}
}


func TestAuthorizeSystemPowerRequiresAdmin(t *testing.T) {
    for _, action := range []string{actionSystemReboot, actionSystemShutdown} {
        if err := authorizeAction(Request{UserID: "operator", Role: string(RoleOperator), Action: action}); err == nil {
            t.Fatalf("operator was allowed for %s", action)
        }
    }
}


func TestAuthorizeSystemPowerRequiresTrustedPeer(t *testing.T) {
    for _, action := range []string{actionSystemReboot, actionSystemShutdown} {
        request := Request{UserID: "admin", Role: string(RoleAdmin), Action: action}
        if err := authorizeActionWithPeer(request, PeerCredentials{UID: 2000}, 1000); err == nil {
            t.Fatalf("untrusted peer was allowed for %s", action)
        }
        if err := authorizeActionWithPeer(request, PeerCredentials{UID: 1000}, 1000); err != nil {
            t.Fatalf("trusted peer was rejected for %s: %v", action, err)
        }
    }
}
