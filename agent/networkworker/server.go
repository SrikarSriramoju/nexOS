package networkworker

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net"
	"os/user"
	"strconv"
	"syscall"
	"time"
)

const (
	ProtocolVersion = "v1"
	ActionConfigure = "network.configure"
	StatusSuccess   = "SUCCESS"
	StatusFailure   = "FAILURE"
	workerIOTimeout = 20 * time.Second
)

type Request struct {
	Version   string `json:"version"`
	RequestID string `json:"requestId"`
	Action    string `json:"action"`
	Interface string `json:"interface"`
	Method    string `json:"method"`
	Address   string `json:"address,omitempty"`
	Gateway   string `json:"gateway,omitempty"`
	Up        *bool  `json:"up,omitempty"`
}
type Data struct {
	Interface  string `json:"interface"`
	Method     string `json:"method"`
	Configured bool   `json:"configured"`
}
type Response struct {
	Version   string  `json:"version"`
	RequestID string  `json:"requestId"`
	Status    string  `json:"status"`
	Error     *string `json:"error,omitempty"`
	Data      *Data   `json:"data,omitempty"`
}

func peerUID(conn *net.UnixConn) (uint32, error) {
	raw, err := conn.SyscallConn()
	if err != nil {
		return 0, err
	}
	var uid uint32
	var inner error
	err = raw.Control(func(fd uintptr) {
		var cred *syscall.Ucred
		cred, inner = syscall.GetsockoptUcred(int(fd), syscall.SOL_SOCKET, syscall.SO_PEERCRED)
		if cred != nil {
			uid = cred.Uid
		}
	})
	if err != nil {
		return 0, err
	}
	return uid, inner
}

func AuthenticatePeer(conn *net.UnixConn, allowedUser string) error {
	u, err := user.Lookup(allowedUser)
	if err != nil {
		return err
	}
	want, err := strconv.ParseUint(u.Uid, 10, 32)
	if err != nil {
		return err
	}
	got, err := peerUID(conn)
	if err != nil {
		return err
	}
	if got != uint32(want) {
		return fmt.Errorf("peer UID %d is not authorized", got)
	}
	return nil
}

func readRequest(conn net.Conn) (Request, error) {
	data, err := io.ReadAll(io.LimitReader(conn, 4097))
	if err != nil {
		return Request{}, fmt.Errorf("INVALID_REQUEST")
	}
	if len(data) == 0 || len(data) > 4096 {
		return Request{}, fmt.Errorf("INVALID_REQUEST")
	}
	dec := json.NewDecoder(bytes.NewReader(data))
	dec.DisallowUnknownFields()
	var req Request
	if err := dec.Decode(&req); err != nil {
		return req, fmt.Errorf("INVALID_REQUEST")
	}
	var extra any
	if err := dec.Decode(&extra); err != io.EOF {
		return req, fmt.Errorf("INVALID_REQUEST")
	}
	return req, nil
}

func sendError(conn net.Conn, id, code string) {
	c := code
	resp := Response{Version: ProtocolVersion, RequestID: id, Status: StatusFailure, Error: &c}
	if err := json.NewEncoder(conn).Encode(resp); err != nil {
		log.Printf("network worker response write error request=%s: %v", id, err)
	}
}

func HandleConnection(conn net.Conn) {
	defer conn.Close()
	_ = conn.SetDeadline(time.Now().Add(workerIOTimeout))
	u, ok := conn.(*net.UnixConn)
	if !ok {
		sendError(conn, "req-unknown", "INTERNAL_ERROR")
		return
	}
	if err := AuthenticatePeer(u, "nexos-agent"); err != nil {
		sendError(conn, "req-unknown", "UNAUTHORIZED")
		return
	}
	req, err := readRequest(conn)
	if err != nil {
		sendError(conn, "req-unknown", err.Error())
		return
	}
	if err := ValidateRequest(&req); err != nil {
		sendError(conn, req.RequestID, err.Error())
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), workerIOTimeout)
	defer cancel()
	data, err := Perform(ctx, req)
	if err != nil {
		sendError(conn, req.RequestID, err.Error())
		return
	}
	resp := Response{Version: ProtocolVersion, RequestID: req.RequestID, Status: StatusSuccess, Data: &data}
	if err := json.NewEncoder(conn).Encode(resp); err != nil {
		log.Printf("network worker response write error request=%s: %v", req.RequestID, err)
	}
}
