package mfengine

import (
	"context"
	"errors"
	"net"
	"net/netip"
	"sync"
	"time"

	"golang.org/x/crypto/ssh"
)

// A route lives for one generation. A late handshake, network callback, or
// keepalive from a retired generation cannot enable a replacement connection.
type torrentRoute struct {
	ctx      context.Context
	cancel   context.CancelFunc
	state    string
	client   *ssh.Client
	sessions map[*Session]struct{}
}

func newRoute(state string) *torrentRoute {
	ctx, cancel := context.WithCancel(context.Background())
	return &torrentRoute{ctx: ctx, cancel: cancel, state: state, sessions: make(map[*Session]struct{})}
}

var routeMu sync.Mutex
var active = newRoute("off")
var blocked = errors.New("Торрент-сеть остановлена. Проверьте VPN в настройках торрентов")

func TunnelState() string {
	routeMu.Lock()
	defer routeMu.Unlock()
	return active.state
}

// Hold the gate across teardown and session construction. Closing a Session
// never needs the gate: the native read context is cancelled first.
func replaceLocked(state string) *torrentRoute {
	old := active
	old.cancel()
	if old.client != nil {
		old.client.Close()
	}
	for s := range old.sessions {
		s.shutdown()
	}
	active = newRoute(state)
	return active
}

func SetTunnelEnabled(enabled bool) {
	routeMu.Lock()
	defer routeMu.Unlock()
	if enabled {
		replaceLocked("setup")
	} else {
		replaceLocked("off")
	}
}

func TunnelNetworkLost() {
	routeMu.Lock()
	defer routeMu.Unlock()
	if active.state == "connecting" || active.state == "connected" {
		replaceLocked("network")
	}
}

func (r *torrentRoute) fail(state string) {
	routeMu.Lock()
	defer routeMu.Unlock()
	if active == r {
		replaceLocked(state)
	}
}

func ConnectTunnel(address, user, password, pin string) {
	routeMu.Lock()
	defer routeMu.Unlock()
	if active.state == "off" {
		return
	}
	r := replaceLocked("connecting")
	endpoint, err := netip.ParseAddrPort(address)
	if err != nil || endpoint.Port() == 0 || endpoint.Addr().Zone() != "" || user == "" || password == "" || len(pin) != 50 || pin[:7] != "SHA256:" {
		r.state = "setup"
		return
	}
	go r.connect(endpoint.String(), user, password, pin)
}

func (r *torrentRoute) connect(address, user, password, pin string) {
	ctx, cancel := context.WithTimeout(r.ctx, 15*time.Second)
	defer cancel()
	socket, err := (&net.Dialer{}).DialContext(ctx, "tcp", address)
	if err != nil {
		r.fail("server")
		return
	}
	stop := context.AfterFunc(ctx, func() { socket.Close() })
	reason := "server"
	cfg := ssh.ClientConfig{User: user, Auth: []ssh.AuthMethod{ssh.Password(password)},
		HostKeyCallback: func(_ string, _ net.Addr, key ssh.PublicKey) error {
			if ssh.FingerprintSHA256(key) != pin {
				reason = "key"
				return blocked
			}
			reason = "auth"
			return nil
		}}
	conn, channels, requests, err := ssh.NewClientConn(socket, address, &cfg)
	if !stop() || err != nil {
		socket.Close()
		r.fail(reason)
		return
	}
	client := ssh.NewClient(conn, channels, requests)
	routeMu.Lock()
	if active != r {
		routeMu.Unlock()
		client.Close()
		return
	}
	r.client = client
	r.state = "connected"
	routeMu.Unlock()
	go func() { client.Wait(); r.fail("lost") }()
	r.keepAlive(client)
}

func (r *torrentRoute) keepAlive(client *ssh.Client) {
	ticker := time.NewTicker(10 * time.Second)
	defer ticker.Stop()
	for {
		select {
		case <-r.ctx.Done():
			return
		case <-ticker.C:
			// OpenSSH can reply "unsupported". Any authenticated reply proves liveness.
			timeout := time.AfterFunc(8*time.Second, func() { r.fail("lost") })
			_, _, err := client.SendRequest("keepalive@openssh.com", true, nil)
			timeout.Stop()
			if err != nil {
				r.fail("lost")
				return
			}
		}
	}
}

// No local hostname resolution. direct-tcpip passes the original host to the
// authenticated SSH server. No UDP ASSOCIATE, SOCKS or direct fallback.
func (r *torrentRoute) DialContext(ctx context.Context, network, addr string) (net.Conn, error) {
	if r.ctx.Err() != nil || r.client == nil || network != "tcp" && network != "tcp4" && network != "tcp6" {
		return nil, blocked
	}
	conn, err := r.client.DialContext(ctx, network, addr)
	if err != nil {
		var denied *ssh.OpenChannelError
		if errors.As(err, &denied) && denied.Reason == ssh.Prohibited {
			go r.fail("forward")
		}
		return nil, err
	}
	// ssh.Channel does not implement deadlines. Anacrolix needs them during
	// handshake and reads. A bounded in-memory pipe supplies net.Conn semantics.
	return bridge(conn, addr), nil
}
