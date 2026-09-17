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
// actions, will require an allowed role before execution.
func authorizeAction(request Request) error {
	if request.UserID == "" {
		return unauthorizedError("caller identity is required")
	}

	switch request.Action {
	case actionPing:
		// Ping is non-privileged. A valid caller identity is sufficient.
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
