#!/usr/bin/env python3
"""Exact Android test identities for selection and verification."""
import collections
import pathlib
import sys
import unittest
import xml.etree.ElementTree as ET

PKG = "com.musicflow.app."
def ids(cls, *methods):
    return [(PKG + cls, method) for method in methods]

GROUPS = {
    "album": ids("TorrentPlaybackAndroidTest",
                 "torrentAlbumPlaysInBackgroundAndMediaControllerChangesTracks"),
    "engine": ids("TorrentPlaybackAndroidTest", "anacrolixAudioViaTracker",
                  "anacrolixMkvViaTracker", "anacrolixMp4SustainedPlayback",
                  "videoStartsBeforeCompleteAndSeeks", "audioStartsBeforeCompleteAndSeeks"),
    "ui": (ids("TorrentVpnWarningAndroidTest", "cancelDoesNotEnterTorrentMode",
               "confirmationEntersTorrentMode", "rememberChoiceOnlyWhenContinuing",
               "preferencesPersistAndCanReset")
           + ids("TorrentPlayerNavigationAndroidTest", "previousNextAndListControls")
           + ids("PlaybackBackgroundSoakTest", "mediaSessionKeepsPlayingForTwoMinutesWithActivityInBackground")
           + ids("TorrentCatalogScrollAndroidTest", "headerScrollsAwayAndPositionSurvivesPlayerReturn")
           + ids("LocalMediaLibraryAndroidTest", "completedTorrentDownloadsAreSeparatedAndPlayableOffline")),
}
GROUPS["all"] = [identity for group in GROUPS.values() for identity in group]

def verify(cases, expected):
    actual = collections.Counter((c.get("classname"), c.get("name")) for c in cases)
    wanted = collections.Counter(expected)
    if actual != wanted:
        raise AssertionError(f"Missing: {wanted-actual}; unexpected/duplicate: {actual-wanted}")
    for c in cases:
        if any(c.find(tag) is not None for tag in ("failure", "error", "skipped")):
            raise AssertionError(f"Non-passing test: {c.get('classname')}#{c.get('name')}")

def reports(paths):
    return [c for path in paths for p in pathlib.Path(path).rglob("TEST-*.xml")
            for c in ET.parse(p).getroot().iter("testcase")]

class ContractTest(unittest.TestCase):
    def cases(self):
        return [ET.Element("testcase", classname=cls, name=name) for cls, name in GROUPS["all"]]
    def test_partition(self):
        self.assertEqual(len(GROUPS["all"]), 14)
        self.assertEqual(len(set(GROUPS["all"])), 14)
        verify(self.cases(), GROUPS["all"])
    def test_missing_duplicate_unexpected(self):
        cases = self.cases()
        for bad in (cases[:-1], cases[:-1]+[cases[0]], cases+[cases[0]]):
            with self.assertRaises(AssertionError):
                verify(bad, GROUPS["all"])
    def test_failure_error_skip(self):
        for tag in ("failure", "error", "skipped"):
            cases = self.cases()
            ET.SubElement(cases[0], tag)
            with self.assertRaises(AssertionError):
                verify(cases, GROUPS["all"])

if __name__ == "__main__":
    if sys.argv[1:] == ["self-test"]:
        unittest.main(argv=[sys.argv[0]])
    else:
        command, group, *paths = sys.argv[1:]
        expected = GROUPS[group]
        if command == "selection":
            print(",".join(cls+"#"+name for cls, name in expected))
        elif command == "verify":
            verify(reports(paths), expected)
            print(f"{group}: all {len(expected)} required Android tests passed")
        else:
            raise SystemExit("Unknown command")
