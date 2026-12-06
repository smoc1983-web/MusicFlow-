package mfengine

import (
    "context"
    "errors"
    "sync"
    "time"

    "github.com/anacrolix/torrent"
)

// FixtureSeed is used only with private generated media in local integration tests.
// It cannot announce to external trackers or accept non-loopback connections.
type FixtureSeed struct {
    client *torrent.Client
    once sync.Once
}
func OpenFixtureSeed(metadata []byte, root string) (*FixtureSeed,error) {
    meta,_,err:=decodeCatalog(metadata)
    if err!=nil { return nil,err }
    info,err:=meta.UnmarshalInfo()
    if err!=nil || info.Private==nil || !*info.Private {
        return nil,errors.New("fixture must be private")
    }
    meta.Announce=""
    meta.AnnounceList=nil
    meta.Nodes=nil
    meta.UrlList=nil
    cfg:=torrent.NewDefaultClientConfig()
    cfg.DataDir=root
    cfg.SetListenAddr("127.0.0.1:0")
    cfg.DisableIPv6=true
    cfg.NoDHT=true
    cfg.DisablePEX=true
    cfg.DisableUTP=true
    cfg.DisableWebtorrent=true
    cfg.DisableWebseeds=true
    cfg.DisableTrackers=true
    cfg.NoDefaultPortForwarding=true
    cfg.Seed=true
    client,err:=torrent.NewClient(cfg)
    if err!=nil { return nil,err }
    t,err:=client.AddTorrent(meta)
    if err!=nil { client.Close(); return nil,err }
    ctx,cancel:=context.WithTimeout(context.Background(),60*time.Second)
    defer cancel()
    if err=t.VerifyDataContext(ctx); err!=nil {
        client.Close(); return nil,err
    }
    for !t.Complete().Bool() {
        select {
        case <-ctx.Done(): client.Close(); return nil,errors.New("fixture data incomplete")
        case <-time.After(100*time.Millisecond):
        }
    }
    if client.LocalPort()<=0 { client.Close(); return nil,errors.New("fixture listen failed") }
    return &FixtureSeed{client:client},nil
}
func (s *FixtureSeed) Port() int { return s.client.LocalPort() }
func (s *FixtureSeed) Close() { s.once.Do(func(){s.client.Close()}) }
