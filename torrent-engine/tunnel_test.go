package mfengine

import (
	"bytes"
	"crypto/ed25519"
	"crypto/rand"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"sync/atomic"
	"testing"
	"time"

	"github.com/anacrolix/torrent"
	"github.com/anacrolix/torrent/bencode"
	"github.com/anacrolix/torrent/metainfo"
	"golang.org/x/crypto/ssh"
)

func waitForState(t *testing.T, want string) {
	t.Helper()
	for range 500 {
		if TunnelState() == want {
			return
		}
		time.Sleep(10 * time.Millisecond)
	}
	t.Fatalf("want %s, got %s", want, TunnelState())
}

func TestClosedUntilConfigured(t *testing.T) {
	defer SetTunnelEnabled(false)
	SetTunnelEnabled(true)
	waitForState(t, "setup")
	server := httptest.NewServer(http.HandlerFunc(func(http.ResponseWriter, *http.Request) { t.Error("direct request") }))
	defer server.Close()
	if _, err := FetchCatalog(server.URL, 100, false); err == nil {
		t.Fatal("unconfigured catalog")
	}
	ConnectTunnel("unresolved.invalid:22", "demo", "secret", "SHA256:missing")
	waitForState(t, "setup")
}

// Local SSH server can reach exactly two test targets. Neither advertised address
// works directly. A successful piece therefore requires both forwarded channels.
func serveTestTunnel(t *testing.T, destinations map[string]string) (string, string, chan net.Conn, *atomic.Int32) {
	t.Helper()
	_, key, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	signer, err := ssh.NewSignerFromKey(key)
	if err != nil {
		t.Fatal(err)
	}
	cfg := &ssh.ServerConfig{PasswordCallback: func(m ssh.ConnMetadata, p []byte) (*ssh.Permissions, error) {
		if m.User() == "fixture" && string(p) == "local" {
			return nil, nil
		}
		return nil, fmt.Errorf("denied")
	}}
	cfg.AddHostKey(signer)
	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { listener.Close() })
	sockets := make(chan net.Conn, 4)
	count := new(atomic.Int32)
	go func() {
		for {
			sock, err := listener.Accept()
			if err != nil {
				return
			}
			sockets <- sock
			_, channels, requests, err := ssh.NewServerConn(sock, cfg)
			if err != nil {
				continue
			}
			go ssh.DiscardRequests(requests)
			for c := range channels {
				var msg struct {
					Host       string
					Port       uint32
					Origin     string
					OriginPort uint32
				}
				if c.ChannelType() != "direct-tcpip" || ssh.Unmarshal(c.ExtraData(), &msg) != nil {
					c.Reject(ssh.Prohibited, "invalid")
					continue
				}
				dst := destinations[fmt.Sprintf("%s:%d", msg.Host, msg.Port)]
				if dst == "" {
					c.Reject(ssh.Prohibited, "unexpected")
					continue
				}
				conn, err := net.Dial("tcp", dst)
				if err != nil {
					c.Reject(ssh.ConnectionFailed, "fixture")
					continue
				}
				ch, reqs, err := c.Accept()
				if err != nil {
					conn.Close()
					continue
				}
				count.Add(1)
				go ssh.DiscardRequests(reqs)
				go func() { io.Copy(ch, conn); ch.Close() }()
				go func() { io.Copy(conn, ch); conn.Close() }()
			}
		}
	}()
	return listener.Addr().String(), ssh.FingerprintSHA256(signer.PublicKey()), sockets, count
}

func TestTunnelTransferAndLoss(t *testing.T) {
	defer SetTunnelEnabled(false)
	root := t.TempDir()
	data := bytes.Repeat([]byte("original test media"), 65536)
	name := "fixture.mp4"
	file := filepath.Join(root, name)
	if err := os.WriteFile(file, data, 0600); err != nil {
		t.Fatal(err)
	}
	private := true
	info := metainfo.Info{Private: &private, PieceLength: 16384}
	if err := info.BuildFromFilePath(file); err != nil {
		t.Fatal(err)
	}
	raw, err := bencode.Marshal(info)
	if err != nil {
		t.Fatal(err)
	}
	meta := metainfo.MetaInfo{InfoBytes: raw, Announce: "udp://udp.invalid:9090", AnnounceList: metainfo.AnnounceList{{"udp://udp.invalid:9090", "http://tracker.invalid/announce"}}, UrlList: metainfo.UrlList{"http://seed.invalid/"}}
	var buf bytes.Buffer
	if err := meta.Write(&buf); err != nil {
		t.Fatal(err)
	}
	seed, err := OpenFixtureSeed(buf.Bytes(), root)
	if err != nil {
		t.Fatal(err)
	}
	defer seed.Close()
	tracker := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/catalog" {
			io.WriteString(w, "ok")
			return
		}
		out, _ := bencode.Marshal(map[string]any{"interval": 60, "peers": []byte{192, 0, 2, 1, 0x1a, 0xe1}})
		w.Write(out)
	}))
	defer tracker.Close()
	host, pin, sockets, count := serveTestTunnel(t, map[string]string{"tracker.invalid:80": tracker.Listener.Addr().String(), "192.0.2.1:6881": fmt.Sprintf("127.0.0.1:%d", seed.Port())})
	open := func() (*Session, error) {
		return OpenSession(buf.Bytes(), t.TempDir(), name, int64(len(data)), false, 65536, 32768)
	}
	SetTunnelEnabled(true)
	ConnectTunnel(host, "fixture", "local", "SHA256:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA")
	waitForState(t, "key")
	<-sockets
	if _, err := open(); err == nil {
		t.Fatal("session allowed after wrong pin")
	}
	ConnectTunnel(host, "fixture", "local", pin)
	waitForState(t, "connected")
	conn := <-sockets
	response, err := FetchCatalog("http://tracker.invalid/catalog", 100, false)
	if err != nil || string(response) != "200ok" {
		t.Fatalf("catalog: %q %v", response, err)
	}
	s, err := open()
	if err != nil {
		t.Fatal(err)
	}
	defer s.Close()
	if s.client.LocalPort() != 0 {
		t.Fatal("listening socket in protected mode")
	}
	got, err := s.ReadAt(0, 16384)
	if err != nil || !bytes.Equal(got, data[:16384]) || count.Load() < 3 {
		t.Fatalf("piece: %v channels=%d", err, count.Load())
	}
	conn.Close()
	waitForState(t, "lost")
	if _, err := s.ReadAt(16384, 1024); err == nil {
		t.Fatal("continued after loss")
	}
	if _, err := open(); err == nil {
		t.Fatal("fallback after loss")
	}
	if _, err := FetchCatalog(tracker.URL, 100, false); err == nil {
		t.Fatal("catalog fallback after loss")
	}
	SetTunnelEnabled(false)
	waitForState(t, "off")
	if _, err := FetchCatalog(tracker.URL+"/catalog", 100, false); err != nil {
		t.Fatal(err)
	}
	direct, err := OpenSession(buf.Bytes(), t.TempDir(), name, int64(len(data)), true, 65536, 32768)
	if err != nil {
		t.Fatal(err)
	}
	defer direct.Close()
	SetTunnelEnabled(true)
	if _, err := direct.ReadAt(0, 1); err == nil {
		t.Fatal("direct read survived toggle")
	}
}

func TestOnlyHttpTrackers(t *testing.T) {
	r := newRoute("connected")
	defer r.cancel()
	cfg := torrent.NewDefaultClientConfig()
	meta := metainfo.MetaInfo{Announce: "udp://udp.invalid:1234", UrlList: metainfo.UrlList{"http://seed.invalid"}}
	if r.prepare(cfg, &meta) == nil {
		t.Fatal("UDP-only torrent accepted")
	}
	if !cfg.DisableTCP || !cfg.DisableUTP || !cfg.NoDHT || !cfg.DisablePEX || !cfg.DisableWebseeds || !cfg.DisableWebtorrent || cfg.AcceptPeerConnections || len(meta.UrlList) != 0 {
		t.Fatal("unsafe client config")
	}
	if _, err := cfg.TrackerListenPacket("udp", ":0"); err == nil {
		t.Fatal("packet socket allowed")
	}
}

// Used only on a CI host via adb reverse. Not compiled into the mobile library.
func TestAndroidHost(t *testing.T) {
	ready := os.Getenv("MUSICFLOW_FIXTURE_READY")
	if ready == "" {
		t.Skip("requires adb reverse")
	}
	root := t.TempDir()
	file := filepath.Join(root, "original.mp4")
	if err := os.WriteFile(file, bytes.Repeat([]byte("original test media"), 524288), 0600); err != nil {
		t.Fatal(err)
	}
	private := true
	info := metainfo.Info{Private: &private, PieceLength: 16384}
	if err := info.BuildFromFilePath(file); err != nil {
		t.Fatal(err)
	}
	raw, err := bencode.Marshal(info)
	if err != nil {
		t.Fatal(err)
	}
	meta := metainfo.MetaInfo{InfoBytes: raw, Announce: "http://tracker.invalid/announce"}
	var buf bytes.Buffer
	if err := meta.Write(&buf); err != nil {
		t.Fatal(err)
	}
	seed, err := OpenFixtureSeed(buf.Bytes(), root)
	if err != nil {
		t.Fatal(err)
	}
	defer seed.Close()
	drop := make(chan struct{}, 1)
	tracker := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/catalog":
			w.Write(buf.Bytes())
		case "/drop":
			drop <- struct{}{}
		default:
			out, _ := bencode.Marshal(map[string]any{"interval": 60, "peers": []byte{192, 0, 2, 1, 0x1a, 0xe1}})
			w.Write(out)
		}
	}))
	defer tracker.Close()
	host, pin, clients, count := serveTestTunnel(t, map[string]string{"tracker.invalid:80": tracker.Listener.Addr().String(), "192.0.2.1:6881": fmt.Sprintf("127.0.0.1:%d", seed.Port())})
	_, port, _ := net.SplitHostPort(host)
	if err := os.WriteFile(ready, []byte(port+" "+pin+"\n"), 0600); err != nil {
		t.Fatal(err)
	}
	select {
	case <-drop:
		(<-clients).Close()
		if count.Load() < 4 {
			t.Fatal("missing SSH forwards")
		}
	case <-time.After(100 * time.Second):
		t.Fatal("Android client timeout")
	}
}
