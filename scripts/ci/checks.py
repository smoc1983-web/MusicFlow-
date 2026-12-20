"""Small, offline checks shared by local verification and GitHub Actions."""
import os
from pathlib import Path
import subprocess
import sys
import xml.etree.ElementTree as ET

BOTH = {'phone', 'tv'}
PKG = 'java/com/musicflow/app/'
TV_FILES = {'app/src/main/' + PKG + n + '.kt' for n in ('TelevisionControls','TelevisionScreen')}
PHONE_FILES = {'app/src/main/' + PKG + 'MobileAppearance.kt',
               'app/src/main/' + PKG + 'MobileLivePlayback.kt',
               'app/src/main/' + PKG + 'MobileCinemaSearch.kt',
               'app/src/androidTest/' + PKG + 'OfficialUpgradeAndroidTest.kt',
               'app/src/androidTest/' + PKG + 'MobileParityAndroidTest.kt',
               'app/src/test/' + PKG + 'MobileCinemaSearchTest.kt'}


def targets(paths):
    result = set()
    for path in paths:
        if (path.endswith(('.md','.rst')) and ('/' not in path or path.startswith('docs/'))
                or path.startswith('.github/release-assets/')):
            continue
        if path.startswith(('app/src/tv/', 'app/src/tvUnit/', 'app/src/tvAndroidTest/')) or path in TV_FILES:
            result.add('tv')
        elif path in PHONE_FILES:
            result.add('phone')
        else:
            return BOTH.copy()
    return result


def git(*args):
    return subprocess.check_output(['git', *args]).decode('utf-8', 'surrogateescape')


def changed():
    base = os.getenv('BASE')
    if os.environ['GITHUB_EVENT_NAME'] == 'workflow_dispatch':
        return BOTH, False
    try:
        if not base or base == '0'*40:
            base = git('merge-base','origin/main','HEAD').strip()
        paths = git('diff','--no-renames','--name-only','-z',base,'HEAD').split('\0')[:-1]
        # Check the whole branch on code pushes, including a superseded run.
        if targets(paths) and os.environ['GITHUB_REF'] != 'refs/heads/main':
            common = git('merge-base','origin/main','HEAD').strip()
            paths += git('diff','--no-renames','--name-only','-z',common,'HEAD').split('\0')[:-1]
        release = any(p.startswith(('app/src/main/', 'torrent-engine/', 'gradle/')) or
                      p in ('app/build.gradle.kts','build.gradle.kts','settings.gradle.kts','gradle.properties')
                      for p in paths if 'phone' in targets([p]))
        return targets(paths), release
    except subprocess.CalledProcessError:
        # A force-push must never turn into a documentation-only success.
        return BOTH, False


def check_jobs(scope, required, native, phone, tv):
    expected = ['success'] + ['success' if needed else 'skipped' for needed in
                              (required, 'phone' in required, 'tv' in required)]
    actual = [scope, native, phone, tv]
    if actual != expected:
        raise ValueError(f'plan/native/phone/tv: expected {expected}, got {actual}')
    print('Verified:', sorted(required) or 'documentation only')


def check_reports(xml):
    cases = [case for doc in xml for case in ET.fromstring(doc).iter('testcase')]
    ids = {(case.attrib['classname'], case.attrib['name']) for case in cases}
    if not cases or len(ids) != len(cases) or any(
            case.find(tag) is not None for case in cases for tag in ('error','failure','skipped')):
        raise ValueError('Missing, duplicate, skipped or failing JUnit cases')
    print(len(cases), 'passed')
    return ids


if __name__ == '__main__':
    command, *args = sys.argv[1:]
    if command == 'plan':
        required, release = changed()
        with open(os.environ['GITHUB_OUTPUT'], 'a') as out:
            for name in sorted(BOTH):
                print(name + '=' + str(name in required).lower(), file=out)
            print('release=' + str(release).lower(), file=out)
            # A TV-only change must never trigger phone packaging.
            print('tv_release=' + str(release or required == {'tv'}).lower(), file=out)
        print('Required:', sorted(required))
    elif command == 'gate':
        scope, phone, tv, *results = args
        if {phone, tv} - {'true','false'}:
            raise ValueError('Incomplete plan')
        check_jobs(scope, {k for k,v in [('phone', phone),('tv', tv)] if v == 'true'}, *results)
    elif command == 'unit':
        classes = {c.split('.')[-1] for c,_ in check_reports(
            p.read_bytes() for p in Path(args[0]).glob('TEST-*.xml'))}
        files = (p for folder in ('test','tvUnit') for p in Path('app/src',folder).rglob('*Test.kt'))
        for path in files:
            if path.stem not in classes:
                raise ValueError('Missing test class: ' + path.stem)
    else:
        sys.exit('Unknown command')
