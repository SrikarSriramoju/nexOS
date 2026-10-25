package main

import (
	"context"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io"
	"log"
	"net"
	"os"
	"os/signal"
	"os/user"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"syscall"
	"time"
)

const (
	protocolVersion    = "v1"
	maxRequestSize     = 64 * 1024
	readTimeout        = 5 * time.Second
	defaultSocketGroup = "nexos-agent-clients"
)

type Request struct {
	Version   string          `json:"version"`
	RequestID string          `json:"requestId"`
	UserID    string          `json:"userId,omitempty"`
	Role      string          `json:"role,omitempty"`
	Action    string          `json:"action"`
	Payload   json.RawMessage `json:"payload,omitempty"`
}

type Response struct {
	Version   string         `json:"version"`
	RequestID string         `json:"requestId,omitempty"`
	OK        bool           `json:"ok"`
	Data      map[string]any `json:"data,omitempty"`
	Error     *ErrorResponse `json:"error,omitempty"`
}

type ErrorResponse struct {
	Code    string `json:"code"`
	Message string `json:"message"`
}

type auditRecorder interface {
	Record(AuditEvent) error
}

func main() {
	socketPath := flag.String("socket", "/run/nexos-agent.sock", "Unix domain socket path")
	terminalPath := flag.String("terminal-socket", terminalSocketPath, "Unix terminal stream socket path")
	terminalUser := flag.String("terminal-user", terminalShell, "Restricted Unix user for terminal sessions")
	socketGroup := flag.String("socket-group", defaultSocketGroup, "Unix socket group")
	allowedPeerUser := flag.String("allowed-peer-user", "", "Required: the exact Unix username of the trusted caller (e.g., nexos-backend)")
	flag.Parse()

	if err := validateSocketPath(*socketPath); err != nil {
		log.Fatalf("invalid socket path: %v", err)
	}
	if err := validateSocketPath(*terminalPath); err != nil {
		log.Fatalf("invalid terminal socket path: %v", err)
	}
	groupID, err := lookupGroupID(*socketGroup)
	if err != nil {
		log.Fatalf("invalid socket group: %v", err)
	}
	allowedPeerUID, err := lookupUserUID(*allowedPeerUser)
	if err != nil {
		log.Fatalf("invalid allowed peer user: %v", err)
	}

	if err := os.Remove(*socketPath); err != nil && !os.IsNotExist(err) {
		log.Fatalf("remove stale socket: %v", err)
	}
	if err := os.MkdirAll(filepath.Dir(*socketPath), 0755); err != nil {
		log.Fatalf("create socket directory: %v", err)
	}

	listener, err := net.Listen("unix", *socketPath)
	if err != nil {
		log.Fatalf("listen on unix socket: %v", err)
	}
	defer listener.Close()
	_ = os.Remove(*terminalPath)
	terminalListener, err := net.Listen("unix", *terminalPath)
	if err != nil {
		log.Fatalf("listen on terminal socket: %v", err)
	}
	defer terminalListener.Close()
	if err := os.Chmod(*terminalPath, 0660); err != nil {
		log.Fatalf("set terminal socket permissions: %v", err)
	}
	if err := os.Chown(*terminalPath, 0, groupID); err != nil {
		log.Fatalf("set terminal socket ownership: %v", err)
	}

	if err := os.Chmod(*socketPath, 0660); err != nil {
		log.Fatalf("set socket permissions: %v", err)
	}
	if err := os.Chown(*socketPath, 0, groupID); err != nil {
		log.Fatalf("set socket ownership: %v", err)
	}

	log.Printf("nexos-agent started version=%s socket=%s", protocolVersion, *socketPath)

	stop := make(chan os.Signal, 1)
	signal.Notify(stop, syscall.SIGINT, syscall.SIGTERM)
	defer signal.Stop(stop)

	shutdown := make(chan struct{})
	var wg sync.WaitGroup
	var terminalAcceptWG sync.WaitGroup
	registry := NewActionRegistry()
	audit := NewAuditLogger(configuredAuditPath())
	termManager := newTerminalManager(*terminalUser)
	terminalAcceptWG.Add(1)
	go func() {
		defer terminalAcceptWG.Done()
		for {
			c, e := terminalListener.Accept()
			if e != nil {
				select {
				case <-shutdown:
					return
				default:
					continue
				}
			}
			select {
			case <-shutdown:
				_ = c.Close()
				return
			default:
			}
			wg.Add(1)
			go func() {
				defer wg.Done()
				handleTerminalConnection(c, termManager, audit, allowedPeerUID)
			}()
		}
	}()

	go func() {
		<-stop
		close(shutdown)
		_ = listener.Close()
		_ = terminalListener.Close()
	}()

	for {
		conn, err := listener.Accept()
		if err != nil {
			select {
			case <-shutdown:
				terminalAcceptWG.Wait()
				termManager.closeAll()
				wg.Wait()
				_ = os.Remove(*socketPath)
				_ = os.Remove(*terminalPath)
				log.Printf("nexos-agent stopped")
				return
			default:
				log.Printf("accept error: %v", err)
				continue
			}
		}

		wg.Add(1)
		go func() {
			defer wg.Done()
			handleConnection(conn, registry, audit, allowedPeerUID)
		}()
	}
}

func lookupGroupID(groupName string) (int, error) {
	groupName = strings.TrimSpace(groupName)
	if groupName == "" {
		return 0, fmt.Errorf("socket group is required")
	}
	group, err := user.LookupGroup(groupName)
	if err != nil {
		return 0, fmt.Errorf("lookup group %q: %w", groupName, err)
	}
	gid, err := strconv.Atoi(group.Gid)
	if err != nil || gid < 0 {
		return 0, fmt.Errorf("invalid gid %q for group %q", group.Gid, groupName)
	}
	return gid, nil
}

func lookupUserUID(userName string) (uint32, error) {
	userName = strings.TrimSpace(userName)
	if userName == "" {
		return 0, fmt.Errorf("allowed-peer-user is required")
	}
	u, err := user.Lookup(userName)
	if err != nil {
		return 0, fmt.Errorf("lookup user %q: %w", userName, err)
	}
	uid, err := strconv.ParseUint(u.Uid, 10, 32)
	if err != nil {
		return 0, fmt.Errorf("invalid uid %q for user %q", u.Uid, userName)
	}
	return uint32(uid), nil
}

func handleConnection(conn net.Conn, registry *ActionRegistry, audit auditRecorder, allowedPeerUID uint32) {
	defer conn.Close()
	_ = conn.SetReadDeadline(time.Now().Add(readTimeout))

	decoder := json.NewDecoder(io.LimitReader(conn, maxRequestSize))
	decoder.DisallowUnknownFields()

	var request Request
	if err := decoder.Decode(&request); err != nil {
		writeResponse(conn, Response{Version: protocolVersion, OK: false, Error: &ErrorResponse{Code: errInvalidJSON, Message: "request must contain one valid JSON object"}})
		return
	}

	var extra any
	if err := decoder.Decode(&extra); !errors.Is(err, io.EOF) {
		writeResponse(conn, Response{Version: protocolVersion, RequestID: request.RequestID, OK: false, Error: &ErrorResponse{Code: errInvalidRequest, Message: "request must contain exactly one JSON object"}})
		return
	}

	if err := validateRequest(request); err != nil {
		writeResponse(conn, Response{Version: protocolVersion, RequestID: request.RequestID, OK: false, Error: &ErrorResponse{Code: errInvalidRequest, Message: err.Error()}})
		return
	}

	peer := PeerCredentials{}
	if isPrivilegedAction(request.Action) {
		var err error
		peer, err = getPeerCredentials(conn)
		if err != nil {
			writeResponse(conn, Response{Version: protocolVersion, RequestID: request.RequestID, OK: false, Error: &ErrorResponse{Code: errForbidden, Message: "operating-system caller identity is unavailable"}})
			return
		}
	}

	if err := authorizeActionWithPeer(request, peer, allowedPeerUID); err != nil {
		code := errUnauthorized
		var authErr *authorizationError
		if errors.As(err, &authErr) {
			code = authErr.Code()
		}
		if isPrivilegedAction(request.Action) && peer.UID == allowedPeerUID {
			if auditErr := audit.Record(AuditEvent{
				RequestID: request.RequestID,
				Action:    request.Action,
				Target:    auditTarget(request),
				UserID:    request.UserID,
				Role:      request.Role,
				PeerPID:   peer.PID,
				PeerUID:   peer.UID,
				PeerGID:   peer.GID,
				Phase:     "rejected",
				Outcome:   "denied",
				ErrorCode: code,
			}); auditErr != nil {
				log.Printf("audit write failed for rejected request=%s action=%s: %v", request.RequestID, request.Action, auditErr)
			}
		}
		writeResponse(conn, Response{Version: protocolVersion, RequestID: request.RequestID, OK: false, Error: &ErrorResponse{Code: code, Message: err.Error()}})
		return
	}

	handler, ok := registry.Handler(request.Action)
	if !ok {
		writeResponse(conn, Response{Version: protocolVersion, RequestID: request.RequestID, OK: false, Error: &ErrorResponse{Code: errNotImplemented, Message: "action is not implemented"}})
		return
	}

	ctx, cancel := contextForAction(request.Action)
	defer cancel()

	privileged := isPrivilegedAction(request.Action)
	if privileged {
		if err := audit.Record(AuditEvent{RequestID: request.RequestID, Action: request.Action, UserID: request.UserID, Role: request.Role, PeerPID: peer.PID, PeerUID: peer.UID, PeerGID: peer.GID, Phase: "before", Outcome: "accepted", Target: auditTarget(request)}); err != nil {
			writeResponse(conn, Response{Version: protocolVersion, RequestID: request.RequestID, OK: false, Error: &ErrorResponse{Code: errInternalError, Message: "privileged action audit is unavailable"}})
			return
		}
	}

	data, err := handler(ctx, request)
	if err != nil {
		code := errInternalError
		var actionErr *actionError
		if errors.As(err, &actionErr) {
			code = actionErr.code
		}
		if privileged {
			if auditErr := audit.Record(AuditEvent{RequestID: request.RequestID, Action: request.Action, UserID: request.UserID, Role: request.Role, PeerPID: peer.PID, PeerUID: peer.UID, PeerGID: peer.GID, Phase: "after", Outcome: "failed", ErrorCode: code, Target: auditTarget(request)}); auditErr != nil {
				log.Printf("audit write failed request=%s action=%s: %v", request.RequestID, request.Action, auditErr)
			}
		}
		writeResponse(conn, Response{Version: protocolVersion, RequestID: request.RequestID, OK: false, Error: &ErrorResponse{Code: code, Message: err.Error()}})
		return
	}

	if privileged {
		if auditErr := audit.Record(AuditEvent{RequestID: request.RequestID, Action: request.Action, UserID: request.UserID, Role: request.Role, PeerPID: peer.PID, PeerUID: peer.UID, PeerGID: peer.GID, Phase: "after", Outcome: "success", Target: auditTarget(request)}); auditErr != nil {
			log.Printf("audit completion unavailable request=%s action=%s: %v", request.RequestID, request.Action, auditErr)
			writeResponse(conn, Response{Version: protocolVersion, RequestID: request.RequestID, OK: false, Error: &ErrorResponse{Code: errAuditFailure, Message: "privileged action completed but completion audit could not be persisted"}})
			return
		}
	}

	writeResponse(conn, Response{Version: protocolVersion, RequestID: request.RequestID, OK: true, Data: data})
}

func contextForAction(action string) (context.Context, context.CancelFunc) {
	if action == actionServiceRestart || action == actionMount || action == actionUnmount || action == actionNetworkConfigure || action == actionSystemReboot || action == actionSystemShutdown {
		return context.WithTimeout(context.Background(), 20*time.Second)
	}
	return context.WithCancel(context.Background())
}

func validateRequest(request Request) error {
	if request.Version != protocolVersion {
		return fmt.Errorf("unsupported protocol version")
	}
	if request.RequestID == "" || len(request.RequestID) > 128 {
		return fmt.Errorf("requestId is required and must be at most 128 characters")
	}
	if strings.TrimSpace(request.Action) == "" || len(request.Action) > 128 {
		return fmt.Errorf("action is required and must be at most 128 characters")
	}
	if request.UserID != "" && len(request.UserID) > 128 {
		return fmt.Errorf("userId must be at most 128 characters")
	}
	if request.Role != "" && len(request.Role) > 64 {
		return fmt.Errorf("role must be at most 64 characters")
	}
	if request.Payload != nil && len(request.Payload) > maxRequestSize {
		return fmt.Errorf("payload exceeds request size limit")
	}
	return nil
}

func validateSocketPath(path string) error {
	if strings.TrimSpace(path) == "" {
		return fmt.Errorf("socket path is required")
	}
	if strings.Contains(path, "://") {
		return fmt.Errorf("network socket URLs are forbidden")
	}
	if !filepath.IsAbs(path) {
		return fmt.Errorf("socket path must be absolute")
	}
	return nil
}

func writeResponse(conn net.Conn, response Response) {
	_ = conn.SetWriteDeadline(time.Now().Add(readTimeout))
	if err := json.NewEncoder(conn).Encode(response); err != nil {
		log.Printf("response write error: %v", err)
	}
}

func auditTarget(request Request) string {
	if request.Action == actionSystemReboot {
		return "reboot"
	}
	if request.Action == actionSystemShutdown {
		return "poweroff"
	}
	if request.Action == actionServiceRestart {
		var payload struct {
			Service string `json:"service"`
		}
		_ = json.Unmarshal(request.Payload, &payload)
		return payload.Service
	}
	if request.Action == actionMount {
		var payload mountPayload
		if err := json.Unmarshal(request.Payload, &payload); err != nil || !validMountName(payload.MountName) {
			return ""
		}
		return filepath.Join("/DATA/nexos-mounts", payload.MountName)
	}
	if request.Action == actionNetworkConfigure {
		var payload networkConfigurePayload
		if err := json.Unmarshal(request.Payload, &payload); err != nil || payload.Interface == "" {
			return ""
		}
		return payload.Interface
	}
	if request.Action == actionUnmount {
		var payload unmountPayload
		if err := json.Unmarshal(request.Payload, &payload); err != nil || !validMountName(payload.MountName) {
			return ""
		}
		return filepath.Join("/DATA/nexos-mounts", payload.MountName)
	}
	return ""
}
