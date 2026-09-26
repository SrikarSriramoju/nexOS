package main

import (
	"flag"
	"log"
	"net"
	"os"
	"strconv"

	"github.com/SrikarSriramoju/nexOS/agent/worker"
)

func main() {
	allowedUser := flag.String("allowed-peer-user", "nexos-agent", "Unix user allowed to connect")
	flag.Parse()

	listenPIDStr := os.Getenv("LISTEN_PID")
	listenFDSStr := os.Getenv("LISTEN_FDS")

	if listenPIDStr == "" || listenFDSStr == "" {
		log.Fatalf("Missing LISTEN_PID or LISTEN_FDS. Must be run via systemd socket activation.")
	}

	listenPID, err := strconv.Atoi(listenPIDStr)
	if err != nil || listenPID != os.Getpid() {
		log.Fatalf("Invalid or mismatched LISTEN_PID: expected %d, got %s", os.Getpid(), listenPIDStr)
	}

	listenFDS, err := strconv.Atoi(listenFDSStr)
	if err != nil || listenFDS != 1 {
		log.Fatalf("Invalid LISTEN_FDS: expected 1, got %s", listenFDSStr)
	}

	// systemd passes the first socket as fd 3
	f := os.NewFile(3, "systemd-socket")
	if f == nil {
		log.Fatalf("Failed to retrieve file descriptor 3")
	}
	defer f.Close()

	l, err := net.FileListener(f)
	if err != nil {
		log.Fatalf("Failed to create listener from fd: %v", err)
	}
	defer l.Close()

	log.Printf("Starting nexos-mount-worker listening on systemd socket. Allowed user: %s", *allowedUser)

	if err := worker.Serve(l, *allowedUser); err != nil {
		log.Fatalf("Server error: %v", err)
	}
}
