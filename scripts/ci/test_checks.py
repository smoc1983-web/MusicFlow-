import unittest
from checks import targets, check_jobs, check_reports

class Checks(unittest.TestCase):
    def test_docs(self):
        self.assertEqual(targets(['README.md', 'docs/note.md', 'PROJECT_STATE.md']), set())

    def test_delivery_does_not_rebuild(self):
        self.assertEqual(targets(['.github/release-assets/v0807/unsigned-to-signed.patch.zst.b64']), set())

    def test_platform(self):
        self.assertEqual(targets(['app/src/tv/res/x.xml']), {'tv'})
        self.assertEqual(targets(['app/src/main/java/com/musicflow/app/MobileAppearance.kt']), {'phone'})
        self.assertEqual(targets(['app/src/tvUnit/X.kt', 'app/src/androidTest/java/com/musicflow/app/MobileParityAndroidTest.kt']), {'phone','tv'})

    def test_shared_or_unknown(self):
        for name in ['gradle.properties', 'app/build.gradle.kts', '.github/signing/key',
                     'app/src/main/assets/readme.md', 'app/src/main/java/com/musicflow/app/TvMiniPlayer.kt',
                     'MusicFlowUpdates.kt', 'PlaybackService.kt', 'torrent-engine/go.mod', 'other']:
            self.assertEqual(targets([name]), {'phone','tv'}, name)

    def test_required_jobs(self):
        for bad in ['skipped', 'failure', 'cancelled', '']:
            with self.assertRaises(ValueError):
                check_jobs('success', {'phone'}, 'success', bad, 'skipped')
            with self.assertRaises(ValueError):
                check_jobs(bad, set(), 'skipped', 'skipped', 'skipped')
        check_jobs('success', set(), 'skipped', 'skipped', 'skipped')
        check_jobs('success', {'tv'}, 'success', 'skipped', 'success')

    def test_missing_skipped_or_duplicate_xml(self):
        a='<testcase classname="a" name="b"/>'
        for cases in ['', a+a, '<testcase classname="a" name="b"><skipped/></testcase>']:
            with self.assertRaises(ValueError):
                check_reports(['<testsuite>'+cases+'</testsuite>'])

class Publish(unittest.TestCase):
    def test_existing_asset(self):
        import release
        from pathlib import Path
        f = Path(__file__)
        a = dict(name=f.name, digest='sha256:'+release.sha(f), size=f.stat().st_size, state='uploaded')
        data = dict(tag_name='v0.8.7', draft=False, prerelease=False, target_commitish='abc', assets=[a])
        release.existing(data,'0.8.7','abc',[f])
        for bad in [dict(draft=True), dict(prerelease=True), dict(target_commitish='def'),
                    dict(assets=[dict(a, digest='sha256:wrong')]), dict(assets=[])]:
            with self.assertRaises((ValueError, KeyError)):
                release.existing({**data, **bad},'0.8.7','abc',[f])

class Devices(unittest.TestCase):
    def test_device_coverage(self):
        import device
        self.assertGreaterEqual(sum(len(device.methods(cls)) for cls in device.PHONE), 35)
        self.assertGreaterEqual(len(device.methods('TelevisionAndroidTest','tvAndroidTest')),16)
        self.assertIn('com.musicflow.app.MusicSourcesEmulatorTest#searchAndPlaybackOfAllRegisteredSources',
                      device.methods('MusicSourcesEmulatorTest'))

    def test_android_report(self):
        from device import passing
        ok = 'INSTRUMENTATION_STATUS_CODE: 1\nINSTRUMENTATION_STATUS_CODE: 0\nOK (1 test)\nINSTRUMENTATION_CODE: -1'
        self.assertTrue(passing(ok))
        for bad in ['-1','-2','-3','-4']:
            self.assertFalse(passing(ok.replace(': 0', ': '+bad)))
        self.assertFalse(passing('OK (1 test)'))

class Retry(unittest.TestCase):
    def test_completed_release_does_not_upload_again(self):
        from unittest.mock import patch
        from pathlib import Path
        import os, tempfile, release
        with tempfile.TemporaryDirectory() as tmp:
            self.addCleanup(os.chdir, Path.cwd())
            os.chdir(tmp)
            out = Path('out')
            out.mkdir()
            apk = out/'MusicFlow_1.2.3.apk'
            files = [apk, out/'MusicFlow_1.2.3-third-party-sources.zip', out/'SHA256SUMS.txt']
            for f in files:
                f.write_bytes(b'fixture')
            (out/'commit').write_text('abc')
            assets = [dict(name=f.name,size=f.stat().st_size,state='uploaded',digest='sha256:'+release.sha(f),
                           browser_download_url='https://github.com/owner/name/releases/download/v1.2.3/'+f.name)
                      for f in files]
            item = dict(draft=False,prerelease=False,tag_name='v1.2.3',target_commitish='abc',assets=assets)
            responses = {'releases?per_page=100':[item], 'releases/tags/v1.2.3':item, 'releases/latest':item,
                         'git/ref/tags/v1.2.3':dict(object=dict(sha='abc')), 'releases?per_page=30':[item]}
            with patch.dict(os.environ, VERIFIED_SHA=release.sha(apk), GITHUB_REPOSITORY='owner/name'), \
                    patch.object(release,'api',side_effect=responses.__getitem__), \
                    patch("builtins.print"), patch.object(release,'verify'), patch.object(release.sp,'run') as command:
                release.publish('1.2.3','abc')
                command.assert_called_once_with(['sha256sum','-c','SHA256SUMS.txt'],cwd=out,check=True)
                apk.write_bytes(b'changed')
                with self.assertRaises(ValueError):
                    release.publish('1.2.3','abc')

class TelevisionChannel(unittest.TestCase):
    def test_latest_tv_ignores_drafts_phone_and_bad_tags(self):
        import television
        from unittest.mock import patch
        feed = [dict(tag_name=t, prerelease=p, draft=d) for t,p,d in [
            ('v0.8.99',False,False), ('v0.8.12-tv',True,True), ('v0.8.11-tv',False,False),
            ('v0.8.9-tv',True,False), ('v0.8.10-tv',True,False), ('v0.8.11-dev',True,False)]]
        with patch.object(television,'api',return_value=feed):
            self.assertEqual(television.current(),'0.8.10')
        self.assertEqual(television.filename('0.8.10'),'MusicFlow-TV_0.8.10.apk')

    def test_separate_identities(self):
        from pathlib import Path
        import release,television
        self.assertNotEqual(release.CERT,television.CERT)
        self.assertNotEqual(release.PACKAGE,television.PACKAGE)
        policy = Path('app/src/main/java/com/musicflow/app/TvUpdateChannel.kt').read_text()
        self.assertIn(television.CERT,policy)
        self.assertIn(television.PACKAGE,policy)
        self.assertTrue(television.source())
