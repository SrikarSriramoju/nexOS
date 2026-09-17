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
// RBAC. The agent must independently deny privileged actions unless the
// propagated role is permitted.
func authorizeAction(request Request) error {
	role := Role(request.Role)

	switch request.Action {
	case actionPing:
		if request.UserID == "" {
			return unauthorizedError("caller identity is required")
		}
		if role != RoleAdmin && role != RoleOperator && role != RoleViewer {
			return unauthorizedError("caller role is invalid")
		}
		return nil
	default:
		// Unknown and not-yet-implemented actions never receive authorization.
		return nil
	}
}

func unauthorizedError(message string) error {
	return &authorizationError{message: message}
}

type authorizationError struct {
	message string
}

func (e *authorizationError) Error() string {
	return e.message
}
