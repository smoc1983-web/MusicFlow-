"""Static UI integration checks. Android compilation and device tests are separate."""
from pathlib import Path
import re
base = Path("app/src/main/java/com/musicflow/app")
main = (base / "MainActivity.kt").read_text(encoding="utf-8")
nav = (base / "MusicFlowPrimaryNavigation.kt").read_text(encoding="utf-8")
home = (base / "ZaycevHome.kt").read_text(encoding="utf-8")
cover = (base / "CoverLookup.kt").read_text(encoding="utf-8")
player = (base / "FullPlayerDialog.kt").read_text(encoding="utf-8")
tv = (base / "RuVideoHubTv.kt").read_text(encoding="utf-8")
full = (base / "TvFullscreenActivity.kt").read_text(encoding="utf-8")
mini = (base / "TvMiniPlayer.kt").read_text(encoding="utf-8")
gradle = Path("app/build.gradle.kts").read_text(encoding="utf-8")
# The navigation was moved into its own composable. The old destinations
# remain available from the section selector instead of the primary bar.
sections = re.search(r'musicFlowPrimarySections\s*=\s*listOf\((.*?)\)', nav, re.S)
assert sections, "Primary navigation definition missing"
assert re.findall(r'(\d+)\s+to\s+"([^"]+)"', sections.group(1)) == [
    ("0", "Музыка"), ("6", "Радио"), ("7", "Кино"), ("3", "ТВ"), ("9", "Торренты")
], "Primary navigation must expose all five distinct destinations"
assert 'listOf(2 to "Избранное", 5 to "История", 8 to "Загрузки")' in main
assert "MusicFlowPrimaryNavigation(tab, onSelect" in main
assert "onClick = { onSelect(id) }" in nav
assert 'testTag("primary-navigation")' in nav
assert 'contentDescription = "Поиск"' in main
assert 'Text("Что послушаем?' not in home
assert 'Text("Подборки"' in home and 'Text("Жанры")' in home
assert home.count("DropdownMenu(") >= 2
assert "OutlinedTextField(" in home
assert "onPlay(selected, collected)" in home
assert "onPlay(selected, popularQueue)" in home
assert "onPlay(selected, freshQueue)" in home
assert "TvMiniPlayer(" in main
assert "rotatedToLandscape" in main
assert 'LocalConfiguration.current.orientation' in main
assert "selected = channel" in tv
assert "TvPlaybackHandoff.set(channels, channel, activeSourceId)" in tv
assert 'context.startActivity(Intent(context, TvFullscreenActivity::class.java))' not in tv
assert "TvPlaybackHandoff.clear()" not in full
assert "musicflow_tv_texture_player" in mini and "TvVideoSurfaceBridge.releaseMini(view)" in mini
assert "onExpand: () -> Unit" in mini
assert "1200x1200bb" in cover and "front-1200" in cover
assert "needsUpgrade(provided)" in cover
assert "Brush.verticalGradient" in player
version = re.search(r'versionName\s*=\s*"(\d+)\.(\d+)\.(\d+)"', gradle)
code = re.search(r'versionCode\s*=\s*(\d+)', gradle)
assert version and code, "Missing numeric version identity"
major, minor, patch = map(int, version.groups())
assert int(code.group(1)) == major * 10000 + minor * 100 + patch, "Version identity mismatch"
print(f"MusicFlow {version.group(0)}: UI and TV mini-player integration PASS")
