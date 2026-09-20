package main

import (
	"flag"
	"fmt"
	"log"
	"net"
	"os"

	"github.com/SrikarSriramoju/nexOS/agent/worker"
)

func main() {
	allowedUser := flag.String("allowed-peer-user", "root", "Unix user allowed to connect")
	flag.Parse()

	// systemd passes the first socket as fd 3
	f := os.NewFile(3, "systemd-socket")
	if f == nil {
		log.Fatalf("No socket file descriptor found at fd 3. Must be run via systemd socket activation.")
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
