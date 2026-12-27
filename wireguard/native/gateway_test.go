package main

import (
	"context"
	"fmt"
	"io"
	"net"
	"net/netip"
	"testing"
	"time"

	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun/netstack"
)

func testKeys(t *testing.T) (string, string) {
	t.Helper()
	private, public, err := keyPair()
	if err != nil {
		t.Fatal(err)
	}
	return private, public
}

func TestGateway(t *testing.T) {
	loopback := netip.MustParseAddr("127.0.0.1")
	addresses := []netip.Addr{netip.MustParseAddr("10.215.67.2"), netip.MustParseAddr("fd84:36ea:6f51::2")}
	serverPrivate, serverPublic := testKeys(t)
	clientPrivate, clientPublic := testKeys(t)
	config := gatewayConfig{host: loopback, privateKey: serverPrivate, peerKey: clientPublic, clientAddrs: addresses}
	server, port, err := startGateway(config)
	if err != nil {
		t.Fatal(err)
	}
	defer func() {
		if server != nil {
			server.close()
		}
	}()
	config.port = port
	endpoint := netip.AddrPortFrom(loopback, port)
	clientStack := testPeer(t, clientPrivate, serverPublic, endpoint, addresses)

	for _, family := range []string{"IPv4", "IPv6"} {
		t.Run(family, func(t *testing.T) {
			destination := localUnicastAddress(t, family == "IPv4")
			checkTCP(t, clientStack, destination)
			if server.virtual.latestPacketTime.Load() == 0 {
				t.Fatal("gateway did not record authenticated client traffic")
			}
			udp := udpEcho(t, destination)
			checkUDP(t, clientStack, udp)
			server.forward.setNetwork(0, 1)
			checkUDP(t, clientStack, udp)
		})
	}
	t.Run("remove one companion without interrupting other peers", func(t *testing.T) {
		enroll := func(ipv4, ipv6 string) (*netstack.Net, string) {
			t.Helper()
			private, public := testKeys(t)
			addrs := []netip.Addr{netip.MustParseAddr(ipv4), netip.MustParseAddr(ipv6)}
			key, err := ipcKey(public)
			if err != nil {
				t.Fatal(err)
			}
			if err := server.addCompanionPeer(key, addrs); err != nil {
				t.Fatal(err)
			}
			return testPeer(t, private, serverPublic, endpoint, addrs), public
		}
		destination := localUnicastAddress(t, true)
		first, firstPublic := enroll("10.215.67.3", "fd84:36ea:6f51::3")
		tcp := openTCP(t, first, destination)
		defer tcp.Close()
		checkEcho(t, tcp)
		echo := udpEcho(t, destination)
		udp, err := first.DialUDPAddrPort(netip.AddrPort{}, echo)
		if err != nil {
			t.Fatal(err)
		}
		defer udp.Close()
		checkEcho(t, udp)

		second, secondPublic := enroll("10.215.67.4", "fd84:36ea:6f51::4")
		checkEcho(t, tcp)
		checkEcho(t, udp)
		revoked, err := second.DialUDPAddrPort(netip.AddrPort{}, echo)
		if err != nil {
			t.Fatal(err)
		}
		defer revoked.Close()
		checkEcho(t, revoked)
		standard := openTCP(t, clientStack, destination)
		defer standard.Close()
		checkEcho(t, standard)

		endpoints := server.peerAddresses()
		for _, key := range []string{firstPublic, secondPublic, clientPublic} {
			if endpoints[key] != loopback {
				t.Fatal("gateway did not show the client's Wi-Fi address under its own public key")
			}
		}
		secondKey, err := ipcKey(secondPublic)
		if err != nil {
			t.Fatal(err)
		}
		if err := server.removeCompanionPeer(secondKey); err != nil {
			t.Fatal(err)
		}
		if _, present := server.peerAddresses()[secondPublic]; present {
			t.Fatal("gateway still showed the revoked peer's address")
		}
		checkEcho(t, tcp)
		checkEcho(t, udp)
		checkEcho(t, standard)
		if _, err := revoked.Write([]byte("revoked")); err != nil {
			t.Fatal(err)
		}
		revoked.SetReadDeadline(time.Now().Add(200 * time.Millisecond))
		if n, err := revoked.Read(make([]byte, 16)); n != 0 || err == nil {
			t.Fatal("revoked peer still received traffic")
		}
	})

	t.Run("restart same endpoint", func(t *testing.T) {
		server.close()
		server = nil
		next, _, err := startGateway(config)
		if err != nil {
			t.Fatal(err)
		}
		server = next
	})
}

func testPeer(t *testing.T, private, serverPublic string, endpoint netip.AddrPort, addresses []netip.Addr) *netstack.Net {
	t.Helper()
	virtual, clientStack, err := netstack.CreateNetTUN(addresses, nil, mtu)
	if err != nil {
		t.Fatal(err)
	}
	client := device.NewDevice(virtual, conn.NewDefaultBind(), device.NewLogger(device.LogLevelSilent, ""))
	t.Cleanup(client.Close)
	clientKey, _ := ipcKey(private)
	serverKey, _ := ipcKey(serverPublic)
	if err := client.IpcSet(fmt.Sprintf("private_key=%s\npublic_key=%s\nendpoint=%s\nallowed_ip=0.0.0.0/0\nallowed_ip=::/0\n", clientKey, serverKey, endpoint)); err != nil {
		t.Fatal(err)
	}
	if err := client.Up(); err != nil {
		t.Fatal(err)
	}
	return clientStack
}

func localUnicastAddress(t *testing.T, ipv4 bool) netip.Addr {
	t.Helper()
	addresses, err := net.InterfaceAddrs()
	if err != nil {
		t.Fatal(err)
	}
	for _, address := range addresses {
		prefix, err := netip.ParsePrefix(address.String())
		if err == nil && prefix.Addr().IsGlobalUnicast() && prefix.Addr().Is4() == ipv4 {
			return prefix.Addr()
		}
	}
	t.Skip("No local unicast address for this IP family")
	return netip.Addr{}
}

func checkTCP(t *testing.T, client *netstack.Net, destination netip.Addr) {
	t.Helper()
	socket := openTCP(t, client, destination)
	defer socket.Close()
	checkEcho(t, socket)
}

func openTCP(t *testing.T, client *netstack.Net, destination netip.Addr) net.Conn {
	t.Helper()
	listener, err := net.ListenTCP("tcp", net.TCPAddrFromAddrPort(netip.AddrPortFrom(destination, 0)))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { listener.Close() })
	go func() {
		if socket, err := listener.Accept(); err == nil {
			defer socket.Close()
			io.Copy(socket, socket)
		}
	}()
	ctx, cancel := context.WithTimeout(context.Background(), 4*time.Second)
	defer cancel()
	socket, err := client.DialContextTCPAddrPort(ctx, listener.Addr().(*net.TCPAddr).AddrPort())
	if err != nil {
		t.Fatal(err)
	}
	return socket
}

func udpEcho(t *testing.T, destination netip.Addr) netip.AddrPort {
	t.Helper()
	listener, err := net.ListenUDP("udp", net.UDPAddrFromAddrPort(netip.AddrPortFrom(destination, 0)))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { listener.Close() })
	go func() {
		buf := make([]byte, 2048)
		for {
			n, who, err := listener.ReadFromUDPAddrPort(buf)
			if err != nil {
				return
			}
			listener.WriteToUDPAddrPort(buf[:n], who)
		}
	}()
	return listener.LocalAddr().(*net.UDPAddr).AddrPort()
}

func checkUDP(t *testing.T, client *netstack.Net, destination netip.AddrPort) {
	t.Helper()
	socket, err := client.DialUDPAddrPort(netip.AddrPort{}, destination)
	if err != nil {
		t.Fatal(err)
	}
	defer socket.Close()
	checkEcho(t, socket)
}

func checkEcho(t *testing.T, socket net.Conn) {
	t.Helper()
	socket.SetDeadline(time.Now().Add(4 * time.Second))
	const payload = "TetherFuseNet test"
	if _, err := io.WriteString(socket, payload); err != nil {
		t.Fatal(err)
	}
	reply := make([]byte, len(payload))
	if _, err := io.ReadFull(socket, reply); err != nil {
		t.Fatal(err)
	}
	if string(reply) != payload {
		t.Fatalf("unexpected reply %q", reply)
	}
}
