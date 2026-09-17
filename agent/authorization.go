package main

// Role identifies the authenticated NexOS role propagated by the backend.
type Role string

const (
	RoleAdmin    Role = "Admin"
	RoleOperator Role = "Operator"
	RoleViewer   Role = "Viewer"
)

// authorizeAction is defense in depth. The backend authenticates the
// application user, while the agent verifies the OS-level transport identity.
// An application role alone must never grant root-level authority.
func authorizeAction(request Request, peer PeerCredentials, allowedPeerUID uint32, hasAllowedPeerUID bool) error {
	if request.UserID == "" {
		return unauthorizedError("caller identity is required")
	}

	switch request.Action {
	case actionPing:
		return nil
	case actionServiceRestart:
		if !hasAllowedPeerUID {
			return forbiddenError("privileged peer identity is not configured")
		}
		if peer.UID != allowedPeerUID {
			return forbiddenError("operating-system caller is not trusted")
		}
		if !isDefinedRole(request.Role) {
			return unauthorizedError("caller role is required for this action")
		}
		if request.Role != string(RoleAdmin) && request.Role != string(RoleOperator) {
			return forbiddenError("caller role is not permitted for this action")
		}
		return nil
	default:
		return nil
	}
}

func isDefinedRole(role string) bool {
	switch Role(role) {
	case RoleAdmin, RoleOperator, RoleViewer:
		return true
	default:
		return false
	}
}

func unauthorizedError(message string) error {
	return &authorizationError{code: errUnauthorized, message: message}
}

func forbiddenError(message string) error {
	return &authorizationError{code: errForbidden, message: message}
}

type authorizationError struct {
	code    string
	message string
}

func (e *authorizationError) Error() string { return e.message }
func (e *authorizationError) Code() string  { return e.code }
