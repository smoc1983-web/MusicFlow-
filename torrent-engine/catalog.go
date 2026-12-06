package mfengine

import (
    "bytes"
    "encoding/hex"
    "encoding/json"
    "errors"
    "fmt"
    "strings"
    "unicode/utf8"

    "github.com/anacrolix/torrent/metainfo"
)

type catalogFile struct {
    Path string `json:"path"`
    Size int64 `json:"size"`
    Offset int64 `json:"offset"`
}
type catalogMetadata struct {
    Name string `json:"name"`
    Key string `json:"key"`
    PieceLength int64 `json:"pieceLength"`
    MultiFile bool `json:"multiFile"`
    Files []catalogFile `json:"files"`
}

const maxTorrentTotal int64 = 8 << 40

func validateComponent(s string) bool {
    return validComponent(s) && utf8.ValidString(s) && strings.TrimSpace(s) != "" && len(s) <= 1024
}

// Validate both v1 and hybrid layouts before any client or file storage is opened.
func decodeCatalog(data []byte) (meta *metainfo.MetaInfo, result catalogMetadata, err error) {
    defer func() {
        if recover() != nil {
            meta = nil
            result = catalogMetadata{}
            err = errors.New("invalid torrent metadata")
        }
    }()
    if len(data) == 0 || len(data) > 2<<20 { return nil, result, errors.New("invalid metadata size") }
    meta, err = metainfo.Load(bytes.NewReader(data))
    if err != nil { return nil, result, err }
    info, err := meta.UnmarshalInfo()
    if err != nil { return nil, result, err }
    if !info.HasV1() || info.PieceLength <= 0 || info.PieceLength > 8<<20 ||
        !validateComponent(info.BestName()) || info.BestName() == metainfo.NoName ||
        strings.Contains(info.Attr,"l") || len(info.SymlinkPath) != 0 ||
        info.MetaVersion < 0 || info.MetaVersion > 2 || len(info.Files) > 1000 ||
        (len(info.Files) > 0 && info.Length != 0) {
        return nil, result, errors.New("unsupported torrent metadata")
    }
    result.Name = info.BestName()
    hash := meta.HashInfoBytes()
    result.Key = hex.EncodeToString(hash[:])
    result.PieceLength = info.PieceLength
    result.MultiFile = len(info.Files) > 0
    var total int64
    paths := map[string]catalogFile{}
    visible := map[string]catalogFile{}
    validatePath := func(parts []string) (string,error) {
        for _, part := range parts {
            if !validateComponent(part) { return "",errors.New("unsafe torrent path") }
        }
        full := strings.Join(append([]string{result.Name},parts...),"/")
        if len(full) > 1024 { return "",errors.New("torrent path too long") }
        return full,nil
    }
    for f := range info.UpvertedV1Files() {
        if f.Length < 0 || f.Length > maxTorrentTotal-total || strings.Contains(f.Attr,"l") ||
            len(f.SymlinkPath) != 0 || (result.MultiFile && len(f.BestPath()) == 0) {
            return nil,result,errors.New("invalid file length or attributes")
        }
        // Check the unused alternate spelling too; never let storage select an unsafe alias.
        for _, parts := range [][]string{f.Path,f.PathUtf8} {
            if _, err := validatePath(parts); err != nil { return nil,result,err }
        }
        path, err := validatePath(f.BestPath())
        if err != nil { return nil,result,err }
        if _, exists := paths[path]; exists { return nil,result,errors.New("duplicate torrent path") }
        record := catalogFile{path,f.Length,total}
        paths[path] = record
        if !strings.Contains(f.Attr,"p") {
            visible[path] = record
            if !info.HasV2() { result.Files = append(result.Files,record) }
        }
        total += f.Length
    }
    if total <= 0 || int64(len(info.Pieces)) != 20*((total-1)/info.PieceLength+1) {
        return nil,result,errors.New("invalid v1 piece hashes")
    }
    for path := range paths {
        for i := strings.LastIndex(path,"/"); i >= 0; i = strings.LastIndex(path[:i],"/") {
            if _, exists := paths[path[:i]]; exists { return nil,result,errors.New("file/directory collision") }
        }
    }
    if info.HasV2() {
        // Check the tree before UpvertedFiles (malformed roots can panic in the upstream helper).
        var treeErr error
        count := 0
        info.FileTree.Walk(nil,func(path []string,node *metainfo.FileTree) {
            if treeErr != nil { return }
            if len(path)>64 { treeErr=errors.New("file tree too deep"); return }
            if _, e := validatePath(path); e != nil { treeErr=e; return }
            if !node.IsDir() {
                count++
                if count>1000 || node.File.Length<0 || node.File.Length>maxTorrentTotal ||
                    (node.File.Length>0 && len(node.File.PiecesRoot)!=32) ||
                    (node.File.PiecesRoot!="" && len(node.File.PiecesRoot)!=32) {
                    treeErr=errors.New("invalid hybrid file tree")
                }
            }
        })
        if treeErr != nil { return nil,result,treeErr }
        for f := range info.UpvertedFilesIter() {
            path,e := validatePath(f.BestPath())
            if e!=nil { return nil,result,e }
            v1,ok := visible[path]
            if !ok || v1.Size!=f.Length || v1.Offset!=f.TorrentOffset {
                return nil,result,errors.New("hybrid layouts disagree")
            }
            result.Files=append(result.Files,v1)
            delete(visible,path)
        }
        if len(visible)!=0 { return nil,result,errors.New("hybrid files missing") }
    }
    if len(result.Files)==0 { return nil,result,fmt.Errorf("no files") }
    return meta,result,nil
}

// Parse only; no network, file writes or native legacy library.
func CatalogJSON(data []byte) (string,error) {
    _,catalog,err:=decodeCatalog(data)
    if err!=nil { return "",err }
    encoded,err:=json.Marshal(catalog)
    return string(encoded),err
}
