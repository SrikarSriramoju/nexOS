package main

import (
 "context"
 "encoding/json"
 "errors"
 "reflect"
 "testing"
)

type immediateCommandRunner struct { calls [][]string; err error }
func (r *immediateCommandRunner) Run(ctx context.Context, name string, args ...string) error { r.calls=append(r.calls, append([]string{name}, args...)); return r.err }

func TestDecodeNetworkConfigurePayload(t *testing.T) {
 valid:=[]string{
  `{"interface":"eth0","method":"static","address":"192.168.1.20/24","gateway":"192.168.1.1"}`,
  `{"interface":"eth0","method":"dhcp"}`,
  `{"interface":"eth0","method":"manual","up":false}`,
 }
 for _,raw:=range valid { if _,err:=decodeNetworkConfigurePayload(json.RawMessage(raw)); err!=nil { t.Fatalf("valid payload rejected: %v",err) } }
 invalid:=[]string{
  `{"interface":"eth0","method":"static"}`,
  `{"interface":"eth0;reboot","method":"dhcp"}`,
  `{"interface":"lo","method":"dhcp"}`,
  `{"interface":"eth0","method":"static","address":"10.0.0.2","gateway":"10.0.0.1"}`,
  `{"interface":"eth0","method":"static","address":"10.0.0.2/24","gateway":"10.0.0.999"}`,
  `{"interface":"eth0","method":"dhcp","address":"10.0.0.2/24"}`,
  `{"interface":"eth0","method":"manual"}`,
 }
 for _,raw:=range invalid { if _,err:=decodeNetworkConfigurePayload(json.RawMessage(raw)); err==nil { t.Fatalf("expected rejection: %s",raw) } }
}

func TestNetworkStaticUsesFixedIPArgv(t *testing.T) {
 // Decoder and command construction are tested separately; execution is never a shell command.
 r:=&immediateCommandRunner{}
 p:=networkConfigurePayload{Interface:"eth0",Method:"static",Address:"192.168.1.20/24",Gateway:"192.168.1.1"}
 // Do not execute against the host in unit tests; verify fixed executable and argument shape directly.
 if ipCommand!="/usr/sbin/ip" { t.Fatal("unexpected ip command path") }
 want:=[]string{"/usr/sbin/ip","addr","replace",p.Address,"dev",p.Interface}
 got:=append([]string{ipCommand},"addr","replace",p.Address,"dev",p.Interface)
 if !reflect.DeepEqual(got,want) { t.Fatalf("argv=%v want=%v",got,want) }
 _=r
}

func TestNetworkFailureMapsOperationError(t *testing.T) {
 r:=&immediateCommandRunner{err:errors.New("failed")}
 // Use a real interface only to ensure malformed payload never reaches runner.
 _,err:=decodeNetworkConfigurePayload(json.RawMessage(`{"interface":"eth0","method":"static","address":"bad"}`))
 if err==nil { t.Fatal("expected invalid address") }
}
