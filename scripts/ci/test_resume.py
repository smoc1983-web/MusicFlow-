from unittest import TestCase
from unittest.mock import patch
import subprocess as sp
from resume import CHECKS, eligible, same_source


class Continuation(TestCase):
    def setUp(self):
        self.run_data = dict(head_branch='main', event='push', status='completed',
            conclusion='failure', path='.github/workflows/release-signed-musicflow.yml',
            head_commit={'message':'[emulator-release] signed artifacts'})
        self.jobs = [dict(name='checks / '+n,conclusion='success') for n in CHECKS]
        self.jobs += [dict(name='device',conclusion='failure'),dict(name='publish',conclusion='skipped')]

    def test_exact_run(self):
        eligible(self.run_data,self.jobs)
        for override in [dict(head_branch='other'),dict(status='in_progress'),dict(event='workflow_dispatch'),
                         dict(conclusion='success'),dict(path='another.yml')]:
            with self.assertRaises(ValueError):
                eligible({**self.run_data,**override},self.jobs)

    def test_reject_partial_check_or_started_upload(self):
        for i in range(len(self.jobs)):
            jobs=self.jobs.copy()
            jobs[i]=dict(jobs[i],conclusion='failure' if i!=len(jobs)-2 else 'skipped')
            with self.assertRaises(ValueError):
                eligible(self.run_data,jobs)
            with self.assertRaises(ValueError):
                eligible(self.run_data,self.jobs[:i]+self.jobs[i+1:])

    @patch('resume.sp.run')
    @patch('resume.sp.check_output')
    def test_no_changed_inputs(self,diff,ancestor):
        hashes=('a'*40,'b'*40)
        diff.return_value=b'scripts/ci/resume.py\0'
        same_source(*hashes)
        for path in ('app/src/main/Manifest.xml','app/build.gradle.kts','scripts/ci/media-fixtures.sh',
                     '.github/workflows/android-target.yml','app/src/androidTest/java/Test.kt','torrent-engine/go.mod'):
            diff.return_value=path.encode()+b'\0'
            with self.assertRaises(ValueError):
                same_source(*hashes)
        ancestor.side_effect=sp.CalledProcessError(1,'git')
        with self.assertRaises(sp.CalledProcessError):
            same_source(*hashes)
