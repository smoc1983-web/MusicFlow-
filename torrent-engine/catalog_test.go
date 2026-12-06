package mfengine

import (
    "testing"
    "strings"
    "github.com/anacrolix/torrent/metainfo"
    "github.com/anacrolix/torrent/bencode"
)
func catalogBytes(t *testing.T, info metainfo.Info) []byte {
    t.Helper()
    raw,err:=bencode.Marshal(info)
    if err!=nil { t.Fatal(err) }
    b,err:=bencode.Marshal(metainfo.MetaInfo{InfoBytes:raw})
    if err!=nil { t.Fatal(err) }
    return b
}
func TestCatalogMultiFileAndOffsets(t *testing.T) {
    info:=metainfo.Info{Name:"Album",PieceLength:4,Pieces:make([]byte,40),Files:[]metainfo.FileInfo{
        {Length:3,Path:[]string{"01.wav"}},
        {Length:5,Path:[]string{"CD2","02.wav"}},
    }}
    _,c,err:=decodeCatalog(catalogBytes(t,info))
    if err!=nil {t.Fatal(err)}
    if !c.MultiFile || len(c.Files)!=2 || c.Files[1].Offset!=3 || c.Files[1].Path!="Album/CD2/02.wav" || len(c.Key)!=40 { t.Fatalf("%+v",c) }
}
func TestCatalogSingleFile(t *testing.T) {
    info:=metainfo.Info{Name:"song.wav",PieceLength:4,Length:5,Pieces:make([]byte,40)}
    _,c,err:=decodeCatalog(catalogBytes(t,info))
    if err!=nil || c.MultiFile || len(c.Files)!=1 || c.Files[0].Path!="song.wav" { t.Fatalf("%+v %v",c,err) }
}
func TestCatalogRejectsInvalidLayouts(t *testing.T) {
    for name,change:=range map[string]func(*metainfo.Info){
        "traversal":func(i *metainfo.Info){i.Files[1].Path=[]string{"..","bad"}},
        "duplicate":func(i *metainfo.Info){i.Files[1].Path=i.Files[0].Path},
        "collision":func(i *metainfo.Info){i.Files[1].Path=[]string{"01.wav","child"}},
        "symlink":func(i *metainfo.Info){i.Files[1].Attr="l"},
        "negative":func(i *metainfo.Info){i.Files[1].Length=-1},
        "piece count":func(i *metainfo.Info){i.Pieces=i.Pieces[:20]},
        "bad root":func(i *metainfo.Info){i.Name=strings.Repeat("a",1025)},
    } {
        t.Run(name,func(t *testing.T){
            info:=metainfo.Info{Name:"Album",PieceLength:4,Pieces:make([]byte,40),Files:[]metainfo.FileInfo{
                {Length:3,Path:[]string{"01.wav"}},{Length:5,Path:[]string{"02.wav"}},
            }}
            change(&info)
            if _,err:=CatalogJSON(catalogBytes(t,info));err==nil {t.Fatal("invalid layout accepted")}
        })
    }
}
