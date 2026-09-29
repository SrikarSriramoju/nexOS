package main

import (
	"log"
	"net"
	"os"
	"strconv"

	"github.com/SrikarSriramoju/nexOS/agent/networkworker"
)

func main() {
	pid := os.Getenv("LISTEN_PID")
	fds := os.Getenv("LISTEN_FDS")
	if pid == "" || fds != "1" {
		log.Fatal("network worker must be run via systemd socket activation")
	}
	p, err := strconv.Atoi(pid)
	if err != nil || p != os.Getpid() {
		log.Fatalf("invalid LISTEN_PID: %s", pid)
	}
	f := os.NewFile(3, "network-worker-socket")
	if f == nil {
		log.Fatal("failed to retrieve socket fd")
	}
	defer f.Close()
	l, err := net.FileListener(f)
	if err != nil {
		log.Fatalf("failed to create listener: %v", err)
	}
	defer l.Close()
	log.Printf("nexos-network-worker started")
	for {
		conn, err := l.Accept()
		if err != nil {
			log.Printf("accept failed: %v", err)
			continue
		}
		go networkworker.HandleConnection(conn)
	}
}
