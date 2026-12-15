package mfengine

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/netip"
	"net/url"
	"time"

	"github.com/anacrolix/torrent"
	"github.com/anacrolix/torrent/metainfo"
)

type peerConn struct {
	net.Conn
	remote net.Addr
}

func (c peerConn) RemoteAddr() net.Addr { return c.remote }
func (c peerConn) LocalAddr() net.Addr  { return &net.TCPAddr{IP: net.IPv4zero} }
func bridge(channel net.Conn, addr string) net.Conn {
	end, pipe := net.Pipe()
	copyStream := func(to, from net.Conn) {
		io.Copy(to, from)
		pipe.Close()
		channel.Close()
	}
	go copyStream(pipe, channel)
	go copyStream(channel, pipe)
	if peer, err := netip.ParseAddrPort(addr); err == nil {
		return peerConn{end, net.TCPAddrFromAddrPort(peer)}
	}
	return end
}

func (r *torrentRoute) prepare(cfg *torrent.ClientConfig, meta *metainfo.MetaInfo) error {
	if r.state == "off" {
		return nil
	}
	if r.state != "connected" {
		return blocked
	}
	// Disable both built-in listen networks and their outbound dialers, then
	// supply exactly one outgoing TCP dialer before adding the torrent.
	cfg.DisableTCP = true
	cfg.DisableUTP = true
	cfg.NoDHT = true
	cfg.DisablePEX = true
	cfg.DisableWebtorrent = true
	cfg.DisableWebseeds = true
	cfg.AcceptPeerConnections = false
	cfg.NoDefaultPortForwarding = true
	cfg.HTTPProxy = nil
	cfg.HTTPDialContext = r.DialContext
	cfg.TrackerDialContext = r.DialContext
	cfg.TrackerListenPacket = func(string, string) (net.PacketConn, error) { return nil, blocked }
	// UDP tracker clients may resolve DNS before calling TrackerListenPacket.
	meta.Nodes = nil
	meta.UrlList = nil
	tiers := meta.AnnounceList
	if len(tiers) == 0 {
		tiers = metainfo.AnnounceList{{meta.Announce}}
	}
	meta.Announce = ""
	meta.AnnounceList = nil
	for _, tier := range tiers {
		var safe []string
		for _, raw := range tier {
			u, err := url.Parse(raw)
			if err == nil && (u.Scheme == "http" || u.Scheme == "https") && u.Hostname() != "" {
				safe = append(safe, raw)
			}
		}
		if len(safe) > 0 {
			meta.AnnounceList = append(meta.AnnounceList, safe)
		}
	}
	if len(meta.AnnounceList) == 0 {
		return errors.New("Для защищённого режима нужен HTTP или HTTPS трекер. UDP и DHT отключены")
	}
	return nil
}

// FetchCatalog performs a single bounded request. Kotlin validates every
// redirect against its per-stage allowlist. Prefix is the three-digit HTTP code.
func FetchCatalog(raw string, limit int64, cover bool) ([]byte, error) {
	routeMu.Lock()
	r := active
	state := r.state
	routeMu.Unlock()
	if state != "off" && state != "connected" {
		return nil, blocked
	}
	if limit < 1 || limit > 4<<20 {
		return nil, errors.New("invalid request limit")
	}
	timeout := 35 * time.Second
	if cover {
		timeout = 12 * time.Second
	}
	ctx, cancel := context.WithTimeout(r.ctx, timeout)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, "GET", raw, nil)
	if err != nil {
		return nil, errors.New("Недопустимый адрес")
	}
	req.Header.Set("User-Agent", "MusicFlow/0.7.100")
	transport := &http.Transport{DisableKeepAlives: true, TLSHandshakeTimeout: 10 * time.Second}
	if state == "connected" {
		transport.DialContext = r.DialContext
	}
	resp, err := transport.RoundTrip(req)
	if err != nil {
		return nil, errors.New("Каталог недоступен")
	}
	defer resp.Body.Close()
	code := []byte(fmt.Sprintf("%03d", resp.StatusCode))
	if resp.StatusCode >= 300 && resp.StatusCode < 400 {
		return append(code, resp.Header.Get("Location")...), nil
	}
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return code, nil
	}
	body, err := io.ReadAll(io.LimitReader(resp.Body, limit+1))
	if err != nil {
		return nil, errors.New("Ошибка чтения каталога")
	}
	if int64(len(body)) > limit {
		return nil, errors.New("Ответ слишком большой")
	}
	return append(code, body...), nil
}
