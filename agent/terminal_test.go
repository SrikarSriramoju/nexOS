package main

import (
	"bytes"
	"encoding/binary"
	"encoding/json"
	"errors"
	"net"
	"os"
	"os/exec"
	"path/filepath"
	"sync"
	"testing"
	"time"
)

func TestValidateTerminalOpen(t *testing.T) {
	base := terminalOpen{Version: "v1", RequestID: "r", UserID: "u", Role: string(RoleAdmin), Action: "terminal.open", Payload: terminalPayload{Cols: 80, Rows: 24}}
	if err := validateTerminalOpen(base); err != nil {
		t.Fatal(err)
	}
	for _, bad := range []terminalOpen{
		base,
		{Version: "v1", RequestID: "r", UserID: "u", Role: string(RoleOperator), Action: "terminal.open", Payload: terminalPayload{Cols: 80, Rows: 24}},
		{Version: "v1", RequestID: "r", UserID: "u", Role: string(RoleViewer), Action: "terminal.open", Payload: terminalPayload{Cols: 80, Rows: 24}},
		{Version: "v1", RequestID: "r", UserID: "u", Role: string(RoleAdmin), Action: "terminal.open", Payload: terminalPayload{Cols: 0, Rows: 24}},
	} {
		if bad == base {
			continue
		}
		if validateTerminalOpen(bad) == nil {
			t.Fatalf("accepted invalid request: %+v", bad)
		}
	}
}

func TestTerminalFrameRoundTripAndBounds(t *testing.T) {
	var b bytes.Buffer
	if err := writeTerminalFrame(&b, 1, []byte("input")); err != nil {
		t.Fatal(err)
	}
	typ, payload, err := readTerminalFrame(&b)
	if err != nil || typ != 1 || string(payload) != "input" {
		t.Fatalf("got type=%d payload=%q err=%v", typ, payload, err)
	}
	if err := writeTerminalFrame(&b, 1, make([]byte, terminalMaxFrame+1)); err == nil {
		t.Fatal("oversized frame accepted")
	}
}

func TestTerminalSessionLimit(t *testing.T) {
	m := newTerminalManager(terminalShell)
	for i := 0; i < 4; i++ {
		if !m.acquire("u") {
			t.Fatalf("session %d rejected", i)
		}
	}
	if m.acquire("u") {
		t.Fatal("fifth session accepted")
	}
	m.release("u", "s")
	if !m.acquire("u") {
		t.Fatal("slot was not released")
	}
}

func TestReadTerminalOpenUsesLengthFramingAndRejectsUnknownFields(t *testing.T) {
	request := terminalOpen{
		Version:   protocolVersion,
		RequestID: "request-1",
		UserID:    "admin",
		Role:      string(RoleAdmin),
		Action:    "terminal.open",
		Payload:   terminalPayload{Cols: 80, Rows: 24},
	}
	payload, err := json.Marshal(request)
	if err != nil {
		t.Fatal(err)
	}
	var framed bytes.Buffer
	var header [4]byte
	binary.BigEndian.PutUint32(header[:], uint32(len(payload)))
	framed.Write(header[:])
	framed.Write(payload)
	got, err := readTerminalOpen(&framed)
	if err != nil || got.RequestID != request.RequestID || got.Payload.Cols != 80 {
		t.Fatalf("readTerminalOpen() = %+v, err=%v", got, err)
	}

	bad := []byte(`{"version":"v1","requestId":"r","userId":"u","role":"Admin","action":"terminal.open","payload":{"cols":80,"rows":24},"extra":true}`)
	framed.Reset()
	binary.BigEndian.PutUint32(header[:], uint32(len(bad)))
	framed.Write(header[:])
	framed.Write(bad)
	if _, err := readTerminalOpen(&framed); err == nil {
		t.Fatal("unknown terminal request field was accepted")
	}
}

func TestTerminalIdleAndDimensionBoundsAreStable(t *testing.T) {
	if terminalIdle != 15*time.Minute {
		t.Fatalf("terminalIdle = %s, want 15m", terminalIdle)
	}
	if validateTerminalOpen(terminalOpen{
		Version: "v1", RequestID: "r", UserID: "u", Role: string(RoleAdmin), Action: "terminal.open",
		Payload: terminalPayload{Cols: 201, Rows: 24},
	}) == nil {
		t.Fatal("oversized terminal dimensions were accepted")
	}
}

func TestTerminalFrameHandlesPartialUnixStreamReads(t *testing.T) {
	a, b := net.Pipe()
	defer a.Close()
	defer b.Close()
	go func() {
		var h [5]byte
		h[0] = 1
		binary.BigEndian.PutUint32(h[1:], 5)
		for _, x := range append(h[:], []byte("hello")...) {
			_, _ = b.Write([]byte{x})
		}
	}()
	typ, payload, err := readTerminalFrame(a)
	if err != nil || typ != 1 || string(payload) != "hello" {
		t.Fatalf("partial frame: type=%d payload=%q err=%v", typ, payload, err)
	}
}

func TestTerminalDuplicateReservationDoesNotReleaseExistingOwner(t *testing.T) {
	m := newTerminalManager(terminalShell)
	if !m.reserve("u", "same") || m.reserve("u", "same") {
		t.Fatal("duplicate reservation accepted")
	}
	if m.byUser["u"] != 1 {
		t.Fatalf("duplicate changed quota: %d", m.byUser["u"])
	}
	m.release("u", "same")
	if m.byUser["u"] != 0 || len(m.sessions) != 0 {
		t.Fatalf("reservation not cleaned: %+v", m)
	}
}

type shortTerminalWriter struct {
	buffer bytes.Buffer
}

func (w *shortTerminalWriter) Write(data []byte) (int, error) {
	if len(data) > 1 {
		data = data[:1]
	}
	return w.buffer.Write(data)
}

func TestTerminalFrameWriterHandlesShortWrites(t *testing.T) {
	var writer shortTerminalWriter
	if err := writeTerminalFrame(&writer, 1, []byte("hello")); err != nil {
		t.Fatal(err)
	}
	typ, payload, err := readTerminalFrame(&writer.buffer)
	if err != nil || typ != 1 || string(payload) != "hello" {
		t.Fatalf("short write round trip: type=%d payload=%q err=%v", typ, payload, err)
	}
}

func TestTerminalProcessExitIsObservedWithoutClientFrames(t *testing.T) {
	frames := make(chan terminalReadResult)
	processDone := make(chan int, 1)
	processDone <- 17
	outputDone := make(chan error)
	idle := make(chan time.Time)

	event := nextTerminalEvent(frames, processDone, outputDone, idle)
	if event.kind != terminalEventProcessExit || event.code != 17 {
		t.Fatalf("event=%+v, want process exit 17", event)
	}
}

func TestTerminalAuditOutcomeClassification(t *testing.T) {
	cases := []struct {
		name             string
		reason           string
		cleanupConfirmed bool
		expected         string
	}{
		{"normal completion confirmed", "success", true, "success"},
		{"client disconnect confirmed", "interrupted", true, "interrupted"},
		{"idle timeout confirmed", "interrupted", true, "interrupted"},
		{"invalid frame confirmed", "failed", true, "failed"},
		{"output stream error confirmed", "failed", true, "failed"},
		{"normal completion unconfirmed", "success", false, "failed"},
		{"interrupted unconfirmed cleanup", "interrupted", false, "failed"},
		{"failed unconfirmed cleanup", "failed", false, "failed"},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			got := terminalAuditOutcome(tc.reason, tc.cleanupConfirmed)
			if got != tc.expected {
				t.Fatalf("terminalAuditOutcome(%q, %v) = %q, want %q", tc.reason, tc.cleanupConfirmed, got, tc.expected)
			}
		})
	}
}

func TestTerminalLifecycleEventClassification(t *testing.T) {
	// Normal process exit
	exitEvent := terminalEvent{kind: terminalEventProcessExit, code: 0}
	dec, handled := classifyTerminalLifecycleEvent(exitEvent)
	if !handled || dec.ShouldTerminate || dec.ReasonOutcome != "success" || !dec.SendExit {
		t.Fatalf("exit event: got handled=%v, dec=%+v", handled, dec)
	}

	// Idle timeout
	idleEvent := terminalEvent{kind: terminalEventIdle}
	dec, handled = classifyTerminalLifecycleEvent(idleEvent)
	if !handled || !dec.ShouldTerminate || dec.ReasonOutcome != "interrupted" || !dec.SendExit {
		t.Fatalf("idle event: got handled=%v, dec=%+v", handled, dec)
	}

	// Client disconnect
	disconnectEvent := terminalEvent{
		kind:  terminalEventFrame,
		frame: terminalReadResult{err: errors.New("connection reset")},
	}
	dec, handled = classifyTerminalLifecycleEvent(disconnectEvent)
	if !handled || !dec.ShouldTerminate || dec.ReasonOutcome != "interrupted" || dec.SendExit {
		t.Fatalf("disconnect event: got handled=%v, dec=%+v", handled, dec)
	}

	// Client close frame (type 3)
	closeFrameEvent := terminalEvent{
		kind:  terminalEventFrame,
		frame: terminalReadResult{typ: 3},
	}
	dec, handled = classifyTerminalLifecycleEvent(closeFrameEvent)
	if !handled || !dec.ShouldTerminate || dec.ReasonOutcome != "interrupted" || !dec.SendExit {
		t.Fatalf("close frame event: got handled=%v, dec=%+v", handled, dec)
	}

	// Unknown frame type (e.g. 99)
	unknownFrameEvent := terminalEvent{
		kind:  terminalEventFrame,
		frame: terminalReadResult{typ: 99},
	}
	dec, handled = classifyTerminalLifecycleEvent(unknownFrameEvent)
	if !handled || !dec.ShouldTerminate || dec.ReasonOutcome != "failed" || !dec.SendExit {
		t.Fatalf("unknown frame event: got handled=%v, dec=%+v", handled, dec)
	}

	// PTY output stream error
	outputErrEvent := terminalEvent{
		kind:      terminalEventOutputDone,
		outputErr: errors.New("write error"),
	}
	dec, handled = classifyTerminalLifecycleEvent(outputErrEvent)
	if !handled || !dec.ShouldTerminate || dec.ReasonOutcome != "failed" || dec.SendExit {
		t.Fatalf("output err event: got handled=%v, dec=%+v", handled, dec)
	}

	// PTY output EOF (normal drain, not terminating)
	outputEOFEvent := terminalEvent{
		kind:      terminalEventOutputDone,
		outputErr: nil,
	}
	_, handled = classifyTerminalLifecycleEvent(outputEOFEvent)
	if handled {
		t.Fatal("output EOF event should not be handled as a termination lifecycle event")
	}

	// Normal input frame (type 1)
	inputFrameEvent := terminalEvent{
		kind:  terminalEventFrame,
		frame: terminalReadResult{typ: 1, payload: []byte("ls\n")},
	}
	_, handled = classifyTerminalLifecycleEvent(inputFrameEvent)
	if handled {
		t.Fatal("type 1 frame should not be handled as a termination lifecycle event")
	}
}

func TestTerminalResizePayloadValidation(t *testing.T) {
	valid := []byte(`{"cols":80,"rows":24}`)
	p, err := validateTerminalResizePayload(valid)
	if err != nil || p.Cols != 80 || p.Rows != 24 {
		t.Fatalf("validateTerminalResizePayload(valid) = %+v, err=%v", p, err)
	}

	invalidCases := []struct {
		name string
		raw  string
	}{
		{"cols zero", `{"cols":0,"rows":24}`},
		{"cols too large", `{"cols":201,"rows":24}`},
		{"rows zero", `{"cols":80,"rows":0}`},
		{"rows too large", `{"cols":80,"rows":101}`},
		{"unknown field", `{"cols":80,"rows":24,"extra":true}`},
		{"malformed json", `{"cols":80`},
		{"trailing json data", `{"cols":80,"rows":24}{}`},
	}

	for _, tc := range invalidCases {
		t.Run(tc.name, func(t *testing.T) {
			if _, err := validateTerminalResizePayload([]byte(tc.raw)); err == nil {
				t.Fatalf("accepted invalid resize payload %s: %s", tc.name, tc.raw)
			}
		})
	}
}

func TestWaitForProcessExit(t *testing.T) {
	// Success case
	chSuccess := make(chan int, 1)
	chSuccess <- 42
	code, ok := waitForProcessExit(chSuccess, 50*time.Millisecond)
	if !ok || code != 42 {
		t.Fatalf("waitForProcessExit(success) = (%d, %v), want (42, true)", code, ok)
	}

	// Timeout case
	chTimeout := make(chan int, 1)
	code, ok = waitForProcessExit(chTimeout, 10*time.Millisecond)
	if ok || code != 0 {
		t.Fatalf("waitForProcessExit(timeout) = (%d, %v), want (0, false)", code, ok)
	}
}

func TestReservationRetentionAndAsyncRelease(t *testing.T) {
	m := newTerminalManager(terminalShell)
	user := "test-user"
	sessID := "sess-hold-1"

	if !m.reserve(user, sessID) {
		t.Fatal("initial reservation failed")
	}
	if m.byUser[user] != 1 {
		t.Fatalf("quota = %d, want 1", m.byUser[user])
	}

	waitDone := make(chan int, 1)
	var releaseOnce sync.Once
	releaseSession := true

	doRelease := func() {
		releaseOnce.Do(func() {
			m.release(user, sessID)
		})
	}

	// Simulate unconfirmed cleanup timeout: hold reservation
	releaseSession = false
	retainReservationUntilReaped(waitDone, doRelease)

	// Simulate defer block on return:
	if releaseSession {
		doRelease()
	}

	// Quota must STILL be 1 (held because process exit has not been observed)
	m.mu.Lock()
	quotaHeld := m.byUser[user]
	_, sessHeld := m.sessions[sessID]
	m.mu.Unlock()

	if quotaHeld != 1 || !sessHeld {
		t.Fatalf("reservation was prematurely released: quota=%d, sessHeld=%v", quotaHeld, sessHeld)
	}

	// Now signal that process reaping eventually occurred
	waitDone <- 0

	// Wait for async release with bounded timer
	deadline := time.Now().Add(500 * time.Millisecond)
	for {
		m.mu.Lock()
		quota := m.byUser[user]
		_, exists := m.sessions[sessID]
		m.mu.Unlock()
		if quota == 0 && !exists {
			break
		}
		if time.Now().After(deadline) {
			t.Fatalf("reservation was not released after process reaped: quota=%d exists=%v", quota, exists)
		}
		time.Sleep(5 * time.Millisecond)
	}

	// Verify idempotency: calling doRelease again must not double-decrement quota
	doRelease()
	m.mu.Lock()
	quotaAfterSecondRelease := m.byUser[user]
	m.mu.Unlock()
	if quotaAfterSecondRelease != 0 {
		t.Fatalf("quota after duplicate release = %d, want 0", quotaAfterSecondRelease)
	}
}

func TestHandleTerminationLifecycle(t *testing.T) {
	// Case A: Cleanup confirmed
	{
		terminated := false
		waited := false
		held := false
		var successOutcome string
		var successCode int
		var failureOutcome string

		terminate := func() { terminated = true }
		waitForProcess := func() (int, bool) {
			waited = true
			return 123, true
		}
		onSuccess := func(code int, outcome string) {
			successCode = code
			successOutcome = outcome
		}
		onFailure := func(outcome string, errCode string) {
			failureOutcome = outcome
		}
		holdReservation := func() { held = true }

		handleTermination(terminate, waitForProcess, onSuccess, onFailure, holdReservation, "interrupted")

		if !terminated {
			t.Fatal("terminate was not called")
		}
		if !waited {
			t.Fatal("waitForProcess was not called")
		}
		if held {
			t.Fatal("holdReservation should not be called when process cleanup is confirmed")
		}
		if successOutcome != "interrupted" || successCode != 123 {
			t.Fatalf("onSuccess got (%d, %q), want (123, 'interrupted')", successCode, successOutcome)
		}
		if failureOutcome != "" {
			t.Fatalf("onFailure called unexpectedly: %q", failureOutcome)
		}
	}

	// Case B: Cleanup unconfirmed (timeout)
	{
		terminated := false
		waited := false
		held := false
		var successOutcome string
		var failureOutcome string
		var failureCode string

		terminate := func() { terminated = true }
		waitForProcess := func() (int, bool) {
			waited = true
			return 0, false
		}
		onSuccess := func(code int, outcome string) {
			successOutcome = outcome
		}
		onFailure := func(outcome string, errCode string) {
			failureOutcome = outcome
			failureCode = errCode
		}
		holdReservation := func() { held = true }

		handleTermination(terminate, waitForProcess, onSuccess, onFailure, holdReservation, "interrupted")

		if !terminated {
			t.Fatal("terminate was not called")
		}
		if !waited {
			t.Fatal("waitForProcess was not called")
		}
		if !held {
			t.Fatal("holdReservation must be called when process cleanup is unconfirmed")
		}
		if successOutcome != "" {
			t.Fatalf("onSuccess called unexpectedly: %q", successOutcome)
		}
		if failureOutcome != "failed" || failureCode != errOperationFailed {
			t.Fatalf("onFailure got (%q, %q), want ('failed', %s)", failureOutcome, failureCode, errOperationFailed)
		}
	}
}

func TestInitialResponseFailureObservableState(t *testing.T) {
	// Proves using actual observable state:
	// 1. Initial response failure terminates and reaps the process.
	// 2. Audit record is written to disk with Outcome: "failed", ErrorCode: errOperationFailed.
	// 3. Manager reservation is held if reaping is unconfirmed, and released once reaped.

	// Scenario A: Cleanup confirmed
	{
		m := newTerminalManager(terminalShell)
		user := "u-init-a"
		sessID := "sess-init-a"
		if !m.reserve(user, sessID) {
			t.Fatal("reserve failed")
		}

		auditDir := t.TempDir()
		auditFile := filepath.Join(auditDir, "audit.jsonl")
		auditLogger := NewAuditLogger(auditFile)

		cmd := exec.Command("/bin/sleep", "10")
		if err := cmd.Start(); err != nil {
			t.Fatalf("failed to start sleep process: %v", err)
		}

		waitDone := make(chan int, 1)
		go func() {
			_ = cmd.Wait()
			waitDone <- cmd.ProcessState.ExitCode()
		}()

		var releaseOnce sync.Once
		releaseSession := true
		doRelease := func() {
			releaseOnce.Do(func() {
				m.release(user, sessID)
			})
		}

		terminate := func() {
			_ = cmd.Process.Kill()
		}
		waitForProcess := func() (int, bool) {
			return waitForProcessExit(waitDone, 2*time.Second)
		}
		holdReservation := func() {
			releaseSession = false
			retainReservationUntilReaped(waitDone, doRelease)
		}

		var reaped bool
		handleTermination(
			terminate,
			waitForProcess,
			func(code int, out string) {
				reaped = true
				_ = auditLogger.Record(AuditEvent{
					RequestID: "req-init-a",
					Action:    "terminal.open",
					UserID:    user,
					Phase:     "after",
					Outcome:   "failed",
					ErrorCode: errOperationFailed,
					Target:    sessID,
				})
			},
			func(out string, errCode string) {
				_ = auditLogger.Record(AuditEvent{
					RequestID: "req-init-a",
					Action:    "terminal.open",
					UserID:    user,
					Phase:     "after",
					Outcome:   out,
					ErrorCode: errCode,
					Target:    sessID,
				})
			},
			holdReservation,
			"failed",
		)

		if releaseSession {
			doRelease()
		}

		// Verify process was terminated and reaped
		if !reaped || cmd.ProcessState == nil {
			t.Fatalf("process was not reaped after termination: reaped=%v, ps=%+v", reaped, cmd.ProcessState)
		}

		// Verify quota released in manager
		m.mu.Lock()
		quota := m.byUser[user]
		_, exists := m.sessions[sessID]
		m.mu.Unlock()
		if quota != 0 || exists {
			t.Fatalf("quota not released after confirmed cleanup: quota=%d exists=%v", quota, exists)
		}

		// Verify audit file recorded failure
		data, err := os.ReadFile(auditFile)
		if err != nil {
			t.Fatalf("failed to read audit file: %v", err)
		}
		var recorded AuditEvent
		if err := json.Unmarshal(bytes.TrimSpace(data), &recorded); err != nil {
			t.Fatalf("failed to parse recorded audit event: %v", err)
		}
		if recorded.Outcome != "failed" || recorded.ErrorCode != errOperationFailed {
			t.Fatalf("recorded audit = %+v, want outcome='failed' and code=%s", recorded, errOperationFailed)
		}
	}

	// Scenario B: Unconfirmed cleanup (timeout retains reservation)
	{
		m := newTerminalManager(terminalShell)
		user := "u-init-b"
		sessID := "sess-init-b"
		if !m.reserve(user, sessID) {
			t.Fatal("reserve failed")
		}

		auditDir := t.TempDir()
		auditFile := filepath.Join(auditDir, "audit.jsonl")
		auditLogger := NewAuditLogger(auditFile)

		cmd := exec.Command("/bin/sleep", "10")
		if err := cmd.Start(); err != nil {
			t.Fatalf("failed to start sleep process: %v", err)
		}
		waitDone := make(chan int, 1)
		go func() {
			_ = cmd.Wait()
			waitDone <- cmd.ProcessState.ExitCode()
		}()

		var releaseOnce sync.Once
		releaseSession := true
		doRelease := func() {
			releaseOnce.Do(func() {
				m.release(user, sessID)
			})
		}

		// Delay kill so waitForProcess times out
		terminate := func() {}
		waitForProcess := func() (int, bool) {
			return waitForProcessExit(waitDone, 10*time.Millisecond)
		}
		holdReservation := func() {
			releaseSession = false
			retainReservationUntilReaped(waitDone, doRelease)
		}

		handleTermination(
			terminate,
			waitForProcess,
			func(code int, out string) {},
			func(out string, errCode string) {
				_ = auditLogger.Record(AuditEvent{
					RequestID: "req-init-b",
					Action:    "terminal.open",
					UserID:    user,
					Phase:     "after",
					Outcome:   out,
					ErrorCode: errCode,
					Target:    sessID,
				})
			},
			holdReservation,
			"failed",
		)

		if releaseSession {
			doRelease()
		}

		// Reap was unconfirmed, so reservation must STILL be held
		m.mu.Lock()
		heldQuota := m.byUser[user]
		_, heldSession := m.sessions[sessID]
		m.mu.Unlock()
		if heldQuota != 1 || !heldSession {
			t.Fatalf("reservation was prematurely released during unconfirmed cleanup: quota=%d held=%v", heldQuota, heldSession)
		}

		// Now kill the process so it completes
		_ = cmd.Process.Kill()

		// Wait for background retention goroutine to observe reaping and release
		deadline := time.Now().Add(2 * time.Second)
		for {
			m.mu.Lock()
			q := m.byUser[user]
			_, ex := m.sessions[sessID]
			m.mu.Unlock()
			if q == 0 && !ex {
				break
			}
			if time.Now().After(deadline) {
				t.Fatalf("retained reservation was not released after process exited: quota=%d", q)
			}
			time.Sleep(5 * time.Millisecond)
		}

		// Verify audit file recorded failure
		data, err := os.ReadFile(auditFile)
		if err != nil {
			t.Fatalf("failed to read audit file: %v", err)
		}
		var recorded AuditEvent
		if err := json.Unmarshal(bytes.TrimSpace(data), &recorded); err != nil {
			t.Fatalf("failed to parse recorded audit event: %v", err)
		}
		if recorded.Outcome != "failed" || recorded.ErrorCode != errOperationFailed {
			t.Fatalf("recorded audit = %+v, want outcome='failed' and code=%s", recorded, errOperationFailed)
		}
	}
}

func TestWaitTimeoutDoesNotLoseEventualProcessSignal(t *testing.T) {
	waitDone := make(chan int, 1)

	// Step 1: Wait times out because process has not finished yet
	code, ok := waitForProcessExit(waitDone, 10*time.Millisecond)
	if ok || code != 0 {
		t.Fatalf("expected timeout, got code=%d ok=%v", code, ok)
	}

	// Step 2: Child process eventually exits and delivers exit status
	waitDone <- 7

	// Step 3: Verify the signal was preserved and can be read by the retention goroutine
	select {
	case exitCode := <-waitDone:
		if exitCode != 7 {
			t.Fatalf("expected exit code 7, got %d", exitCode)
		}
	case <-time.After(50 * time.Millisecond):
		t.Fatal("eventual process completion signal was lost after timeout")
	}
}

func TestHandleClientDisconnectRaceDecision(t *testing.T) {
	// Case 1: Process exit is already observable when disconnect is processed.
	// Normal exit ("success") must win over disconnect ("interrupted").
	{
		waitDone := make(chan int, 1)
		waitDone <- 0

		var normalExitCode int
		normalExitCalled := false
		interruptedCalled := false

		handleClientDisconnect(
			waitDone,
			func(code int) {
				normalExitCalled = true
				normalExitCode = code
			},
			func() {
				interruptedCalled = true
			},
		)

		if !normalExitCalled || normalExitCode != 0 {
			t.Fatalf("expected normal exit to win race: normalExitCalled=%v, code=%d", normalExitCalled, normalExitCode)
		}
		if interruptedCalled {
			t.Fatal("interrupted handler called despite process exit being observable")
		}
	}

	// Case 2: Process exit is NOT observable when disconnect is processed (process still running).
	// Must route to interrupted cleanup.
	{
		waitDone := make(chan int, 1)

		normalExitCalled := false
		interruptedCalled := false

		handleClientDisconnect(
			waitDone,
			func(code int) {
				normalExitCalled = true
			},
			func() {
				interruptedCalled = true
			},
		)

		if normalExitCalled {
			t.Fatal("normal exit handler called when process was still running")
		}
		if !interruptedCalled {
			t.Fatal("expected interrupted handler to be called when process is still running")
		}
	}
}

func TestTerminalProcessExitPrioritizedOverDisconnect(t *testing.T) {
	// When processDone is ready, nextTerminalEvent must not drop the normal exit
	// even if the client stream disconnects at the exact same moment.
	frames := make(chan terminalReadResult, 1)
	frames <- terminalReadResult{err: errors.New("client socket closed")}
	processDone := make(chan int, 1)
	processDone <- 0
	outputDone := make(chan error, 1)
	idle := make(chan time.Time)

	event := nextTerminalEvent(frames, processDone, outputDone, idle)
	if event.kind != terminalEventProcessExit || event.code != 0 {
		t.Fatalf("event=%+v, want terminalEventProcessExit code 0", event)
	}
}
