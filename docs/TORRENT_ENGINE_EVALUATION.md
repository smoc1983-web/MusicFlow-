# Independent torrent engine evaluation — 2026-12-06

Manual TEST 0.7.81: some local audio streams and seeks, other local music fails to discover peers, video fails, catalogue entries do not play. Existing libtorrent4j stays only as a regression baseline for this candidate; no claim that its networking is fixed.

Candidate: https://github.com/anacrolix/torrent (MPL-2.0), independent Go implementation with on-demand reader, seeking, trackers, DHT and PEX. Evaluate Go mobile AAR/NDK integration on arm64 and x86_64; compare Transmission as reserve. Do not copy GPL TorrServer implementation. Preserve source/notice obligations and audit transitive dependencies.

Acceptance gate before replacing libtorrent4j: Android integration (not merely desktop), real controlled seeder via tracker/DHT without injecting peer addresses, original synthetic audio multi-file playlist with session reuse, MP4/MKV including 8 MiB pieces and random byte seek, separate discovered/connected/seeding counts and tracker error, stalled read cancellation, clean session disposal. One public authorized test torrent and real phone validation required; no third-party media embedded in CI. Catalogue metadata failures are independent of engine. No new engine code or native binaries in this commit.
