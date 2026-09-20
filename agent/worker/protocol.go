package worker

import "fmt"

type MountRequest struct {
	Version    string `json:"version"`
	RequestID  string `json:"requestId"`
	Action     string `json:"action"`
	Device     string `json:"device"`
	MountName  string `json:"mountName"`
	FileSystem string `json:"filesystem"`
}

type MountResponse struct {
	Version   string  `json:"version"`
	RequestID string  `json:"requestId"`
	Status    string  `json:"status"`
	Error     *string `json:"error"`
}

const (
	ProtocolVersion = "v1"
	ActionMount     = "mount"
)

// Response Statuses
const (
	StatusSuccess = "SUCCESS"
	StatusFailure = "FAILURE"
)

// Error Types
const (
	ErrInvalidRequest  = "INVALID_REQUEST"
	ErrUnauthorized    = "UNAUTHORIZED"
	ErrForbidden       = "FORBIDDEN"
	ErrNotFound        = "NOT_FOUND"
	ErrConflict        = "CONFLICT"
	ErrOperationFailed = "OPERATION_FAILED"
	ErrTimeout         = "TIMEOUT"
	ErrInternalError   = "INTERNAL_ERROR"
	ErrNotImplemented  = "NOT_IMPLEMENTED"
)

type ErrorCode struct {
	Code    string
	Message string
}

func (e *ErrorCode) Error() string {
	return fmt.Sprintf("%s: %s", e.Code, e.Message)
}

func NewErrorCode(code, message string) *ErrorCode {
	return &ErrorCode{
		Code:    code,
		Message: message,
	}
}
