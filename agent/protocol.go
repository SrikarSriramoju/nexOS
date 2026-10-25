package main

const (
	errInvalidJSON     = "INVALID_JSON"
	errInvalidRequest  = "INVALID_REQUEST"
	errInvalidPayload  = "INVALID_PAYLOAD"
	errNotImplemented  = "NOT_IMPLEMENTED"
	errUnauthorized    = "UNAUTHORIZED"
	errForbidden       = "FORBIDDEN"
	errNotFound        = "NOT_FOUND"
	errConflict        = "CONFLICT"
	errOperationFailed = "OPERATION_FAILED"
	errTimeout         = "TIMEOUT"
	errInternalError   = "INTERNAL_ERROR"
	errAuditFailure    = "AUDIT_FAILURE"
)

// Registered actions are intentionally kept explicit. Adding an action here
// must be accompanied by its schema, authorization, audit, and tests.
const (
	actionPing             = "ping"
	actionServiceRestart   = "service.restart"
	actionMount            = "mount"
	actionUnmount          = "unmount"
	actionSystemReboot     = "system.reboot"
	actionSystemShutdown   = "system.shutdown"
	actionNetworkConfigure = "network.configure"
)
