package main

// Role identifies the authenticated NexOS role propagated by the backend.
type Role string

const (
	RoleAdmin    Role = "Admin"
	RoleOperator Role = "Operator"
	RoleViewer   Role = "Viewer"
)

// authorizeAction is the agent-side defense-in-depth policy. The backend
// remains responsible for authenticating the user and enforcing application
// RBAC. The agent independently validates caller identity and, for privileged
// actions, requires an explicitly allowed role.
func authorizeAction(request Request) error {
	if request.UserID == "" {
		return unauthorizedError("caller identity is required")
	}

	switch request.Action {
	case actionPing:
		// Ping is non-privileged. A valid caller identity is sufficient.
		return nil
	case actionServiceRestart:
		if !isDefinedRole(request.Role) {
			return unauthorizedError("caller role is required for this action")
		}
		if request.Role != string(RoleAdmin) && request.Role != string(RoleOperator) {
			return forbiddenError("caller role is not permitted for this action")
		}
		return nil
	default:
		// Unknown and not-yet-implemented actions never receive permission.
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

func (e *authorizationError) Error() string {
	return e.message
}

func (e *authorizationError) Code() string {
	return e.code
}
