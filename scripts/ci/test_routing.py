"""Simulate event diffs in a tiny repository. No SDK, Gradle or network."""
import os
from pathlib import Path
import subprocess as sp
import tempfile
import unittest
from unittest.mock import patch

from checks import BOTH, changed

PKG = 'app/src/main/java/com/musicflow/app/'
PHONE = PKG + 'MobileAppearance.kt'
TV = 'app/src/tv/AndroidManifest.xml'


class Events(unittest.TestCase):
    def git(self, *args):
        return sp.check_output(['git', *args],text=True).strip()

    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.addCleanup(os.chdir, Path.cwd())
        os.chdir(tmp.name)
        env = patch.dict(os.environ, GITHUB_EVENT_NAME='push', GITHUB_REF='refs/heads/main')
        env.start()
        self.addCleanup(env.stop)
        self.git('init','-q','-b','main')
        self.git('config','user.name','CI')
        self.git('config','user.email','ci@example.org')
        self.commit('README.md', PHONE, TV)
        os.environ['BASE'] = self.git('rev-parse','HEAD')
        self.git('update-ref','refs/remotes/origin/main','HEAD')

    def commit(self,*paths):
        for name in paths:
            p = Path(name)
            p.parent.mkdir(parents=True,exist_ok=True)
            with p.open('a') as f:
                f.write('fixture\n')
        self.git('add','-A')
        self.git('commit','-qm','fixture')

    def test_mobile(self):
        self.commit(PHONE)
        self.assertEqual(changed(), ({'phone'}, True))

    def test_tv(self):
        self.commit(TV)
        self.assertEqual(changed(), ({'tv'}, False))

    def test_shared_runtime(self):
        self.commit(PKG+'PlaybackService.kt')
        self.assertEqual(changed(), (BOTH, True))

    def test_ci_checks_both_without_packaging(self):
        self.commit('.github/workflows/android-target.yml')
        self.assertEqual(changed(), (BOTH, False))

    def test_document(self):
        self.commit('PROJECT_STATE.md')
        self.assertEqual(changed(), (set(), False))

    def test_move_counts_both_paths(self):
        Path(TV).replace(PKG+'MobileLivePlayback.kt')
        self.commit()
        self.assertEqual(changed(), (BOTH, True))

    def test_new_branch_then_superseded_change(self):
        os.environ.update(GITHUB_REF='refs/heads/ci/example',BASE='0'*40)
        self.commit(TV)
        self.assertEqual(changed(), ({'tv'}, False))
        os.environ['BASE'] = self.git('rev-parse','HEAD')
        self.commit(PHONE)
        self.assertEqual(changed()[0], BOTH)
        os.environ['BASE'] = self.git('rev-parse','HEAD')
        self.commit('DEVELOPMENT_JOURNAL.md')
        self.assertEqual(changed(), (set(), False))

    def test_fork_pr(self):
        os.environ.update(GITHUB_EVENT_NAME='pull_request', GITHUB_REF='refs/pull/42/merge')
        self.commit(TV)
        self.assertEqual(changed(), ({'tv'}, False))

    def test_manual_check_never_releases(self):
        os.environ['GITHUB_EVENT_NAME'] = 'workflow_dispatch'
        self.assertEqual(changed(), (BOTH,False))
