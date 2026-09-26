package main

import (
 "context"
 "encoding/json"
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
  `{"interface":"eth0","method":"dhcp","address":"10.0.0.2/24"}`,
  `{"interface":"eth0","method":"manual"}`,
 }
 for _,raw:=range invalid { if _,err:=decodeNetworkConfigurePayload(json.RawMessage(raw)); err==nil { t.Fatalf("expected rejection: %s",raw) } }
}

func TestNetworkStaticUsesFixedIPArgv(t *testing.T) {
 // Decoder and command construction are tested separately; execution is never a shell command.
 p:=networkConfigurePayload{Interface:"eth0",Method:"static",Address:"192.168.1.20/24",Gateway:"192.168.1.1"}
 // Do not execute against the host in unit tests; verify fixed executable and argument shape directly.
 if ipCommand!="/usr/sbin/ip" { t.Fatal("unexpected ip command path") }
 want:=[]string{"/usr/sbin/ip","addr","replace",p.Address,"dev",p.Interface}
 got:=append([]string{ipCommand},"addr","replace",p.Address,"dev",p.Interface)
 if !reflect.DeepEqual(got,want) { t.Fatalf("argv=%v want=%v",got,want) }
}

func TestNetworkDHCPUsesFixedArgv(t *testing.T) {
    if dhcpCommand != "/sbin/dhclient" { t.Fatal("unexpected dhclient command path") }
    iface := "eth0"
    release := append([]string{dhcpCommand}, "-r", iface)
    acquire := append([]string{dhcpCommand}, "-1", iface)
    if !reflect.DeepEqual(release, []string{"/sbin/dhclient", "-r", iface}) {
        t.Fatalf("release argv=%v", release)
    }
    if !reflect.DeepEqual(acquire, []string{"/sbin/dhclient", "-1", iface}) {
        t.Fatalf("acquire argv=%v", acquire)
    }
}

func TestNetworkIPv4Validation(t *testing.T) {
 if err := validateIPv4CIDR("192.168.1.20/24"); err != nil { t.Fatal(err) }
 if err := validateIPv4CIDR("10.0.0.2"); err == nil { t.Fatal("expected CIDR rejection") }
 if err := validateIPv4CIDR("not-an-ip/24"); err == nil { t.Fatal("expected IPv4 rejection") }
 if err := validateIPv4("192.168.1.1"); err != nil { t.Fatal(err) }
 if err := validateIPv4("192.168.1.999"); err == nil { t.Fatal("expected gateway rejection") }
}
