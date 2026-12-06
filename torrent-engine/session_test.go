package mfengine

import "testing"

func TestUnsafeComponents(t *testing.T) {
    for _, name := range []string{"", ".", "..", "a/b", "a\\b", "a:b", "a\x00b"} {
        if validComponent(name) { t.Fatalf("unsafe component accepted: %q", name) }
    }
    if !validComponent("original audio.wav") { t.Fatal("valid filename rejected") }
}

func TestInvalidMetadataRejected(t *testing.T) {
    if s, err := OpenSession([]byte("not bencode"), t.TempDir(), "sample.wav", 123, true, 0, 16384); err == nil {
        s.Close()
        t.Fatal("invalid metadata accepted")
    }
}
