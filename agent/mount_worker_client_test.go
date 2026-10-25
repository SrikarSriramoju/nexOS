package main

import (
	"bufio"
	"context"
	"encoding/json"
	"errors"
	"io"
	"net"
	"reflect"
	"testing"
	"time"
)

type testCloseWriteConn struct{ net.Conn }

func (c *testCloseWriteConn) CloseWrite() error { return nil }

type testReadTimeoutError struct{}

func (testReadTimeoutError) Error() string   { return "read deadline exceeded" }
func (testReadTimeoutError) Timeout() bool   { return true }
func (testReadTimeoutError) Temporary() bool { return true }

type testResponseConn struct {
	net.Conn
	response []byte
	offset   int
	timeout  bool
}

func (c *testResponseConn) Write(p []byte) (int, error) { return len(p), nil }
func (c *testResponseConn) Close() error                { return nil }
func (c *testResponseConn) CloseWrite() error           { return nil }
func (c *testResponseConn) SetDeadline(time.Time) error { return nil }
func (c *testResponseConn) Read(p []byte) (int, error) {
	if c.timeout {
		return 0, testReadTimeoutError{}
	}
	if c.offset == len(c.response) {
		return 0, io.EOF
	}
	n := copy(p, c.response[c.offset:])
	c.offset += n
	return n, nil
}

func TestMountWorkerClientForwardsAndHalfClosesRequest(t *testing.T) {
	socketPath := t.TempDir() + "/mount-worker.sock"
	listener, err := net.Listen("unix", socketPath)
	if err != nil {
		t.Fatal(err)
	}
	defer listener.Close()

	client := &unixMountWorkerClient{
		socketPath: socketPath,
		dial: func(ctx context.Context, network, address string) (net.Conn, error) {
			var d net.Dialer
			return d.DialContext(ctx, network, address)
		},
	}

	serverDone := make(chan error, 1)
	go func() {
		server, acceptErr := listener.Accept()
		if acceptErr != nil {
			serverDone <- acceptErr
			return
		}
		defer server.Close()

		decoder := json.NewDecoder(bufio.NewReader(server))
		var req mountWorkerRequest
		if err := decoder.Decode(&req); err != nil {
			serverDone <- err
			return
		}

		var extra json.RawMessage
		if err := decoder.Decode(&extra); err != io.EOF {
			serverDone <- errors.New("request stream was not half-closed after exactly one JSON object")
			return
		}

		if err := json.NewEncoder(server).Encode(mountWorkerResponse{
			Version:   mountWorkerProtocolVersion,
			RequestID: req.RequestID,
			Status:    mountWorkerStatusSuccess,
			Data: &mountWorkerData{
				Device:         req.Device,
				ResolvedDevice: "/dev/sda1",
				FileSystem:     req.FileSystem,
				MountPoint:     "/DATA/nexos-mounts/usb-test",
				Mounted:        true,
				ReadOnly:       true,
			},
		}); err != nil {
			serverDone <- err
			return
		}
		serverDone <- nil
	}()

	request := mountWorkerRequest{
		Version:    mountWorkerProtocolVersion,
		RequestID:  "worker-client-test",
		Action:     mountWorkerActionMount,
		Device:     "/dev/disk/by-id/usb-Test-1",
		MountName:  "usb-test",
		FileSystem: "vfat",
	}

	got, err := client.Mount(context.Background(), request)
	if err != nil {
		t.Fatal(err)
	}
	want := map[string]any{
		"device":         "/dev/disk/by-id/usb-Test-1",
		"resolvedDevice": "/dev/sda1",
		"mountPoint":     "/DATA/nexos-mounts/usb-test",
		"filesystem":     "vfat",
		"readOnly":       true,
		"mounted":        true,
	}
	if err := <-serverDone; err != nil {
		t.Fatal(err)
	}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("data=%#v, want %#v", got, want)
	}
}

func TestMountWorkerClientRejectsResponseIdentityMismatch(t *testing.T) {
	socketPath := t.TempDir() + "/mount-worker.sock"
	listener, err := net.Listen("unix", socketPath)
	if err != nil {
		t.Fatal(err)
	}
	defer listener.Close()

	client := &unixMountWorkerClient{
		socketPath: socketPath,
		dial: func(ctx context.Context, network, address string) (net.Conn, error) {
			var d net.Dialer
			return d.DialContext(ctx, network, address)
		},
	}

	serverDone := make(chan error, 1)
	go func() {
		server, acceptErr := listener.Accept()
		if acceptErr != nil {
			serverDone <- acceptErr
			return
		}
		defer server.Close()

		var req mountWorkerRequest
		if err := json.NewDecoder(bufio.NewReader(server)).Decode(&req); err != nil {
			serverDone <- err
			return
		}
		if err := json.NewEncoder(server).Encode(mountWorkerResponse{
			Version:   mountWorkerProtocolVersion,
			RequestID: "wrong-id",
			Status:    mountWorkerStatusSuccess,
			Data:      &mountWorkerData{Mounted: true, ReadOnly: true},
		}); err != nil {
			serverDone <- err
			return
		}
		serverDone <- nil
	}()

	_, err = client.Mount(context.Background(), mountWorkerRequest{
		Version:    mountWorkerProtocolVersion,
		RequestID:  "expected-id",
		Action:     mountWorkerActionMount,
		Device:     "/dev/disk/by-id/usb-Test-1",
		MountName:  "usb-test",
		FileSystem: "vfat",
	})
	if err == nil {
		t.Fatal("expected identity mismatch")
	}
	if serverErr := <-serverDone; serverErr != nil {
		t.Fatal(serverErr)
	}
	var actionErr *actionError
	if !errors.As(err, &actionErr) || actionErr.code != errOperationFailed {
		t.Fatalf("error=%v, want %s", err, errOperationFailed)
	}
}

func TestMountWorkerClientRejectsMalformedOrTrailingResponse(t *testing.T) {
	for _, response := range []string{
		`{"version":"v1","requestId":"response-test"`,
		`{"version":"v1","requestId":"response-test"}{}`,
	} {
		client := &unixMountWorkerClient{
			socketPath: mountWorkerSocketPath,
			dial: func(context.Context, string, string) (net.Conn, error) {
				return &testResponseConn{response: []byte(response)}, nil
			},
		}
		_, err := client.Mount(context.Background(), mountWorkerRequest{
			Version:   mountWorkerProtocolVersion,
			RequestID: "response-test",
			Action:    mountWorkerActionMount,
		})
		if err == nil {
			t.Fatalf("expected malformed response rejection for %s", response)
		}
		var actionErr *actionError
		if !errors.As(err, &actionErr) || actionErr.code != errOperationFailed {
			t.Fatalf("error=%v, want %s", err, errOperationFailed)
		}
	}
}

func TestMountWorkerClientMapsWorkerErrors(t *testing.T) {
	tests := []struct {
		name       string
		workerCode string
		want       string
	}{
		{"forbidden", "FORBIDDEN", errForbidden},
		{"not-found", "NOT_FOUND", errNotFound},
		{"timeout", "TIMEOUT", errTimeout},
		{"unknown", "SOMETHING_ELSE", errOperationFailed},
	}
	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			socketPath := t.TempDir() + "/mount-worker.sock"
			listener, err := net.Listen("unix", socketPath)
			if err != nil {
				t.Fatal(err)
			}
			defer listener.Close()

			client := &unixMountWorkerClient{
				socketPath: socketPath,
				dial: func(ctx context.Context, network, address string) (net.Conn, error) {
					var d net.Dialer
					return d.DialContext(ctx, network, address)
				},
			}

			serverDone := make(chan error, 1)
			go func() {
				server, acceptErr := listener.Accept()
				if acceptErr != nil {
					serverDone <- acceptErr
					return
				}
				defer server.Close()

				var req mountWorkerRequest
				if err := json.NewDecoder(bufio.NewReader(server)).Decode(&req); err != nil {
					serverDone <- err
					return
				}
				code := tt.workerCode
				if err := json.NewEncoder(server).Encode(mountWorkerResponse{
					Version:   mountWorkerProtocolVersion,
					RequestID: req.RequestID,
					Status:    "FAILURE",
					Error:     &code,
				}); err != nil {
					serverDone <- err
					return
				}
				serverDone <- nil
			}()

			_, err = client.Mount(context.Background(), mountWorkerRequest{
				Version:    mountWorkerProtocolVersion,
				RequestID:  "error-test",
				Action:     mountWorkerActionMount,
				Device:     "/dev/disk/by-id/usb-Test-1",
				MountName:  "usb-test",
				FileSystem: "vfat",
			})
			if err == nil {
				t.Fatal("expected worker error")
			}
			if serverErr := <-serverDone; serverErr != nil {
				t.Fatal(serverErr)
			}
			var actionErr *actionError
			if !errors.As(err, &actionErr) || actionErr.code != tt.want {
				t.Fatalf("error=%v, want %s", err, tt.want)
			}
		})
	}
}

func TestMountWorkerClientDialFailure(t *testing.T) {
	client := &unixMountWorkerClient{
		socketPath: mountWorkerSocketPath,
		dial: func(context.Context, string, string) (net.Conn, error) {
			return nil, errors.New("socket unavailable")
		},
	}
	_, err := client.Mount(context.Background(), mountWorkerRequest{
		Version:    mountWorkerProtocolVersion,
		RequestID:  "dial-failure",
		Action:     mountWorkerActionMount,
		Device:     "/dev/disk/by-id/usb-Test-1",
		MountName:  "usb-test",
		FileSystem: "vfat",
	})
	if err == nil {
		t.Fatal("expected unavailable worker")
	}
	var actionErr *actionError
	if !errors.As(err, &actionErr) || actionErr.code != errOperationFailed {
		t.Fatalf("error=%v, want %s", err, errOperationFailed)
	}
}

func TestMountWorkerClientFixedProxySocket(t *testing.T) {
	if mountWorkerSocketPath != "/run/nexos-mount-proxy.sock" {
		t.Fatalf("proxy socket path changed: %s", mountWorkerSocketPath)
	}
}

func TestMountWorkerClientTimeout(t *testing.T) {
	server, clientConn := net.Pipe()
	defer server.Close()
	defer clientConn.Close()

	client := &unixMountWorkerClient{
		socketPath: mountWorkerSocketPath,
		dial: func(context.Context, string, string) (net.Conn, error) {
			return &testCloseWriteConn{Conn: clientConn}, nil
		},
	}

	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Millisecond)
	defer cancel()
	_, err := client.Mount(ctx, mountWorkerRequest{
		Version:    mountWorkerProtocolVersion,
		RequestID:  "timeout-test",
		Action:     mountWorkerActionMount,
		Device:     "/dev/disk/by-id/usb-Test-1",
		MountName:  "usb-test",
		FileSystem: "vfat",
	})
	if err == nil {
		t.Fatal("expected timeout")
	}
	var actionErr *actionError
	if !errors.As(err, &actionErr) || actionErr.code != errTimeout {
		t.Fatalf("error=%v, want %s", err, errTimeout)
	}
}

func TestMountWorkerClientResponseReadDeadlineMapsToTimeoutForMountAndUnmount(t *testing.T) {
	for _, test := range []struct {
		name   string
		action string
	}{
		{name: "mount", action: mountWorkerActionMount},
		{name: "unmount", action: mountWorkerActionUnmount},
	} {
		t.Run(test.name, func(t *testing.T) {
			client := &unixMountWorkerClient{
				socketPath: mountWorkerSocketPath,
				dial: func(context.Context, string, string) (net.Conn, error) {
					return &testResponseConn{timeout: true}, nil
				},
			}
			request := mountWorkerRequest{
				Version:   mountWorkerProtocolVersion,
				RequestID: "response-timeout",
				Action:    test.action,
			}
			var err error
			if test.action == mountWorkerActionMount {
				_, err = client.Mount(context.Background(), request)
			} else {
				_, err = client.Unmount(context.Background(), request)
			}
			if err == nil {
				t.Fatal("expected response read timeout")
			}
			var actionErr *actionError
			if !errors.As(err, &actionErr) || actionErr.code != errTimeout {
				t.Fatalf("error=%v, want %s", err, errTimeout)
			}
		})
	}
}
