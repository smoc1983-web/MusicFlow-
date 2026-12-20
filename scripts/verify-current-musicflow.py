#!/usr/bin/env python3
"""Current integration contract; historical layout scripts are retained for reference."""
from pathlib import Path
import re
import runpy
import xml.etree.ElementTree as ET

src = Path("app/src/main/java/com/musicflow/app")
def read(name): return (src / name).read_text(encoding="utf-8")
def require(name, *markers):
    source = read(name)
    for marker in markers:
        assert marker in source, f"{name}: missing {marker}"

runpy.run_path("scripts/verify_v0712.py")
gradle = Path("app/build.gradle.kts").read_text(encoding="utf-8")
assert 'applicationId = "com.musicflow.preview"' in gradle
assert 'applicationIdSuffix = ".dev"' in gradle
assert 'testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"' in gradle
assert 'implementation(files("libs/mfengine.aar"))' in gradle
theme = read("MusicFlowAppearance.kt")
styles = re.findall(r'^\s*([A-Z][A-Z_]+)\("', theme, re.M)
assert styles == ["OBSIDIAN_GLASS", "ARCTIC_CRYSTAL", "PEARL_VISION", "EMERALD_FLOW", "SOLAR_GLASS", "CHRISTMAS_FIREPLACE"], styles
require("MusicFlowAppearance.kt", "firstLaunchStyle(", "if (seasonalApplied) fromSaved(saved) else CHRISTMAS_FIREPLACE")
require("MainActivity.kt", 'getBoolean("christmas_fireplace_789_applied", false)',
        'putBoolean("christmas_fireplace_789_applied", true)', 'putString("ui_theme", selected.name)',
        "LocalMusicFlowPalette provides palette", "MobileThemePicker(", "MobileBackdrop()",
        "RussianRadioScreen(", "CinemaLabScreen(", "RuVideoHubTvScreen(", "TorrentStreamLab(",
        "LocalMediaKind.AUDIO", "LocalMediaKind.VIDEO", "MusicFlowAutoUpdate()",
        "TrackResumeSettings.select", "TvMiniPlayer(")
require("MobileAppearance.kt", "MusicFlowStyle.entries", "ChristmasRoomBackground()", "rememberTvScene(")
require("MusicFlowChristmas.kt", "christmasGlass(", "ChristmasGarland(", "ChristmasBackdrop(")
for name in ("header", "garland", "icon"):
    asset = Path(f"app/src/main/res/drawable-nodpi/musicflow_christmas_{name}.webp")
    raw = asset.read_bytes()
    assert len(raw) > 1000 and raw[:4] == b"RIFF" and raw[8:12] == b"WEBP", asset
manifest = ET.parse("app/src/main/AndroidManifest.xml").getroot()
android = "{http://schemas.android.com/apk/res/android}"
app = manifest.find("application")
assert app.get(android+"label") == "MusicFlow"
assert app.get(android+"icon") == "@mipmap/ic_launcher_christmas"
assert app.get(android+"roundIcon") == app.get(android+"icon")
assert Path("app/src/main/res/mipmap-anydpi-v26/ic_launcher_christmas.xml").is_file()
permissions = {el.get(android+"name") for el in manifest.findall("uses-permission")}
assert {"android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES",
        "android.permission.WAKE_LOCK", "android.permission.WAKE_WIFI_LOCK"} <= permissions
require("MusicFlowUpdates.kt", "parseOfficialReleases", "parseTestReleases",
        "checkArchive(context, temp, update.versionCode)", "signatures(incoming)", "incoming.packageName != context.packageName")
require("MusicFlowAutoUpdate.kt", "MusicFlowUpdates.latestRelease(context)", "MusicFlowBackgroundUpdates.enqueue(context, update)")
require("MusicFlowBackgroundUpdates.kt", "DownloadManager.Request", "VISIBILITY_VISIBLE_NOTIFY_COMPLETED", "MusicFlowUpdates.importVerified(")
require("PlaybackService.kt", "setWakeMode(C.WAKE_MODE_NETWORK)", "playbackJournal.restore()", "playbackJournal.persist()")
require("RussianRadio.kt", "RussianRadioFallback.bundledStations(context)", "RussianRadioFallback.stations(context, applied)")
require("TvPluginManager.kt", "isSafePluginUrl", "instanceFollowRedirects = false")
require("TvEpgParser.kt", 'setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)')
require("TvMiniPlayer.kt", "detectDragGestures", "rememberSaveable", "onExpand: () -> Unit")
for name in ("VkAudioSource.kt", "VkMusicPortal.kt"): assert not (src / name).exists()
assert "org.libtorrent4j:" not in gradle
print("Current MusicFlow source/release integration contract PASS")
