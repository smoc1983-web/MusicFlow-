// MusicFlow's independent adapter; upstream anacrolix/torrent is MPL-2.0.
// Only complete, verified pieces are exposed to the player.
package mfengine

import (
    "bytes"
    "context"
    "encoding/json"
    "errors"
    "fmt"
    "io"
    "strings"
    "sync"
    "time"

    "github.com/anacrolix/torrent"
    "github.com/anacrolix/torrent/metainfo"
    "golang.org/x/time/rate"
)

type Session struct {
    client *torrent.Client
    torrent *torrent.Torrent
    file *torrent.File
    reader torrent.Reader
    ctx context.Context
    cancel context.CancelFunc
    readMu sync.Mutex
    stateMu sync.Mutex
    once sync.Once
    closed bool
}

func validComponent(s string) bool {
    return s != "" && s != "." && s != ".." && !strings.ContainsAny(s, "/\\:\x00")
}

// OpenSession is called with an app-private, freshly created data directory.
func OpenSession(metadata []byte, root string, path string, length int64,
    localOnly bool, downloadLimit int64, readahead int64) (*Session, error) {
    if len(metadata) == 0 || len(metadata) > 2<<20 || length <= 0 ||
        length > 8<<30 || readahead <= 0 || readahead > 32<<20 {
        return nil, errors.New("invalid torrent limits")
    }
    meta, err := metainfo.Load(bytes.NewReader(metadata))
    if err != nil { return nil, err }
    info, err := meta.UnmarshalInfo()
    if err != nil { return nil, err }
    if !info.HasV1() || info.PieceLength <= 0 || info.PieceLength > 8<<20 ||
        !validComponent(info.BestName()) {
        return nil, errors.New("unsupported torrent metadata")
    }
    files := info.UpvertedFiles()
    if len(files) == 0 || len(files) > 1000 { return nil, errors.New("invalid file count") }
    paths := map[string]bool{}
    found := false
    for _, file := range files {
        if file.Length < 0 { return nil, errors.New("invalid file length") }
        for _, component := range file.BestPath() {
            if !validComponent(component) { return nil, errors.New("unsafe torrent path") }
        }
        full := strings.Join(append([]string{info.BestName()}, file.BestPath()...), "/")
        if len(full) > 1024 || paths[full] { return nil, errors.New("duplicate or long torrent path") }
        paths[full] = true
        if full == path && file.Length == length { found = true }
    }
    if !found { return nil, errors.New("selected file does not match metadata") }

    cfg := torrent.NewDefaultClientConfig()
    cfg.DataDir = root
    cfg.ListenPort = 0
    cfg.NoDefaultPortForwarding = true
    cfg.DisableWebtorrent = true
    cfg.MaxUnverifiedBytes = 32 << 20
    if localOnly {
        cfg.SetListenAddr("127.0.0.1:0")
        cfg.DisableIPv6 = true
        cfg.NoDHT = true
        cfg.DisablePEX = true
        cfg.DisableUTP = true
        cfg.DisableWebseeds = true
    }
    if downloadLimit > 0 { cfg.DownloadRateLimiter = rate.NewLimiter(rate.Limit(downloadLimit), 64<<10) }
    client, err := torrent.NewClient(cfg)
    if err != nil { return nil, err }
    t, err := client.AddTorrent(meta)
    if err != nil { client.Close(); return nil, err }
    select {
    case <-t.GotInfo():
    case <-time.After(15*time.Second):
        client.Close()
        return nil, errors.New("torrent metadata timeout")
    }
    for _, f := range t.Files() {
        if f.Path() == path && f.Length() == length {
            ctx, cancel := context.WithCancel(context.Background())
            reader := f.NewReader()
            reader.SetReadahead(readahead)
            return &Session{client: client, torrent: t, file: f, reader: reader, ctx: ctx, cancel: cancel}, nil
        }
    }
    client.Close()
    return nil, errors.New("selected file unavailable")
}

// ReadAt keeps one read head, so sequential reads and seeking update priorities.
func (s *Session) ReadAt(position int64, size int64) ([]byte, error) {
    if position < 0 || size <= 0 || size > 1<<20 || position > s.file.Length() {
        return nil, errors.New("invalid read range")
    }
    s.readMu.Lock()
    defer s.readMu.Unlock()
    if s.ctx.Err() != nil { return nil, s.ctx.Err() }
    if position == s.file.Length() { return []byte{}, nil }
    if size > s.file.Length()-position { size = s.file.Length()-position }
    ctx, cancel := context.WithTimeout(s.ctx, 120*time.Second)
    defer cancel()
    s.reader.SetContext(ctx)
    if _, err := s.reader.Seek(position, io.SeekStart); err != nil { return nil, err }
    data := make([]byte, int(size))
    n, err := io.ReadFull(s.reader, data)
    if n > 0 { return data[:n], nil }
    if err != nil {
        stats := s.torrent.Stats()
        return nil, fmt.Errorf("read failed: %w (connected=%d, discovered=%d, seeders=%d)", err,
            stats.ActivePeers, stats.TotalPeers, stats.ConnectedSeeders)
    }
    return nil, errors.New("empty read")
}

func (s *Session) StatsJson() string {
    s.stateMu.Lock()
    defer s.stateMu.Unlock()
    if s.closed { return "{}" }
    stats := s.torrent.Stats()
    data, _ := json.Marshal(map[string]int64{
        "connected": int64(stats.ActivePeers), "discovered": int64(stats.TotalPeers),
        "seeders": int64(stats.ConnectedSeeders), "received": s.file.BytesCompleted(),
        "networkBytes": stats.BytesReadUsefulData.Int64(),
    })
    return string(data)
}

func (s *Session) Close() {
    s.once.Do(func() {
        s.cancel()
        s.readMu.Lock()
        defer s.readMu.Unlock()
        s.stateMu.Lock()
        defer s.stateMu.Unlock()
        s.closed = true
        s.reader.Close()
        s.client.Close()
    })
}
