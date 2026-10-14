package main

// Role identifies the authenticated NexOS role propagated by the backend.
type Role string

const (
	RoleAdmin    Role = "Admin"
	RoleOperator Role = "Operator"
	RoleViewer   Role = "Viewer"
)

// authorizeAction preserves the application-level policy used by unit tests.
// Privileged execution must additionally pass authorizeActionWithPeer, which
// binds authorization to the operating-system identity of the Unix peer.
func authorizeAction(request Request) error {
	if request.UserID == "" {
		return unauthorizedError("caller identity is required")
	}

	switch request.Action {
	case actionPing:
		return nil
	case actionServiceRestart:
		if !isDefinedRole(request.Role) {
			return unauthorizedError("caller role is required for this action")
		}
		if request.Role != string(RoleAdmin) && request.Role != string(RoleOperator) {
			return forbiddenError("caller role is not permitted for this action")
		}
		return nil
	case actionMount, actionUnmount, actionNetworkConfigure, actionSystemReboot, actionSystemShutdown:
		if !isDefinedRole(request.Role) {
			return unauthorizedError("caller role is required for this action")
		}
		if request.Role != string(RoleAdmin) {
			return forbiddenError("caller role is not permitted for this action")
		}
		return nil
	default:
		return nil
	}
}

// authorizeActionWithPeer is the privileged-operation gate. An application
// role is not sufficient by itself; the Unix peer must also be trusted.
func authorizeActionWithPeer(request Request, peer PeerCredentials, allowedPeerUID uint32) error {
	if err := authorizeAction(request); err != nil {
		return err
	}
	if isPrivilegedAction(request.Action) {
		if peer.UID != allowedPeerUID {
			return forbiddenError("operating-system caller is not trusted")
		}
	}
	return nil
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

func isPrivilegedAction(action string) bool {
	return action == actionServiceRestart || action == actionMount || action == actionUnmount || action == actionNetworkConfigure || action == actionSystemReboot || action == actionSystemShutdown
}
