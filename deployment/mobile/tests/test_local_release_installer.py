"""Exercise installer routing with fake SDK commands; never touch devices."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]

FAKE_TOOL = r'''
import json, os, sys
from pathlib import Path
name = Path(sys.argv[0]).name
args = sys.argv[1:]
with open(os.environ['INSTALLER_TEST_LOG'], 'a') as log:
    log.write(json.dumps([name, *args]) + '\n')
if name == 'flutter' and args == ['devices', '--machine']:
    print(json.dumps([{'id': 'iphone-id', 'targetPlatform': 'ios', 'emulator': False}]
                     if os.environ.get('INSTALLER_TEST_IPHONE') else []))
elif name == 'uname':
    print('Darwin')
elif name == 'route':
    print('interface: en0')
elif name == 'ipconfig' and args[:1] == ['getifaddr']:
    if not os.environ.get('INSTALLER_TEST_NO_LAN_IP') and args[1] == 'en0':
        print('192.168.1.50')
elif name == 'adb':
    if args == ['devices']:
        print('List of devices attached\nemulator-5554\tdevice\nusb-phone\tdevice')
    elif 'getprop' in args:
        print('1' if args[1] == 'emulator-5554' else '0')
    elif 'dumpsys' in args:
        print('versionCode=1 versionName=1.0')
elif name == 'xcrun':
    if args[:4] == ['simctl', 'list', 'devices', 'booted']:
        print('iPhone (11111111-1111-1111-1111-111111111111) (Booted)')
    elif '--json-output' in args:
        Path(args[args.index('--json-output') + 1]).write_text(json.dumps({'result': {'apps': [{}]}}))
elif name == 'curl' and os.environ.get('INSTALLER_TEST_UNHEALTHY'):
    sys.exit(7)
'''


class LocalReleaseInstallerTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        shutil.copy(ROOT / 'localReleaseInstall.sh', self.root)
        (self.root / 'bingo-player').mkdir()
        config = self.root / 'deployment/mobile/production.json'
        config.parent.mkdir(parents=True)
        shutil.copy(ROOT / 'deployment/mobile/production.json', config)
        self.bin = self.root / 'bin'
        self.bin.mkdir()
        if os.name == 'nt':
            python3 = self.bin / 'python3'
            python3.write_text('#!/usr/bin/env bash\nexec python "$@"\n')
            python3.chmod(0o755)
        for name in ('flutter', 'adb', 'xcrun', 'curl', 'uname', 'route', 'ipconfig'):
            tool = self.bin / name
            tool.write_text(f'#!{sys.executable}\n' + FAKE_TOOL)
            tool.chmod(0o755)
        self.log = self.root / 'commands.jsonl'

    def run_installer(self, platform, environment, **extra_env):
        env = dict(os.environ, PATH=f'{self.bin}{os.pathsep}{os.environ["PATH"]}',
                   INSTALLER_TEST_LOG=str(self.log))
        env.pop('LOCAL_API_BASE_URL', None)
        env.update(extra_env)
        if os.name == 'nt':
            env['INSTALLER_FAKE_BIN'] = str(self.bin)
            preflight = subprocess.run(
                [shutil.which('bash') or 'bash', '-c',
                 'expected="$(cygpath -u "$INSTALLER_FAKE_BIN")"; '
                 'for tool in curl uname adb flutter xcrun route ipconfig python3; do '
                 '[[ "$(command -v "$tool")" == "$expected/$tool" ]] || exit 1; done'],
                env=env, capture_output=True, text=True)
            self.assertEqual(0, preflight.returncode, 'Fake tools must precede real tools on PATH')
        result = subprocess.run([shutil.which('bash') or 'bash', str(self.root / 'localReleaseInstall.sh'), platform, environment],
                                env=env, capture_output=True, text=True)
        calls = [json.loads(line) for line in self.log.read_text().splitlines()] if self.log.exists() else []
        return result, calls

    def test_local_android_auto_detects_lan_ip_for_emulator_and_phone(self):
        result, calls = self.run_installer('android', 'dev')
        self.assertEqual(result.returncode, 0, result.stderr)
        build = next(c for c in calls if c[:3] == ['flutter', 'build', 'apk'])
        self.assertIn('--debug', build)
        self.assertIn('--dart-define=BINGO_ENVIRONMENT=dev', build)
        self.assertIn('--dart-define=API_BASE_URL=http://192.168.1.50:8080', build)
        self.assertFalse(any('reverse' in c for c in calls))
        installs = [c for c in calls if c[0] == 'adb' and 'install' in c]
        self.assertTrue(all(c[-1].endswith('/app-debug.apk') for c in installs))

    def test_local_android_loopback_override_uses_reverse_for_emulator_and_phone(self):
        result, calls = self.run_installer(
            'android', 'dev', LOCAL_API_BASE_URL='http://127.0.0.1:8080')
        self.assertEqual(result.returncode, 0, result.stderr)
        build = next(c for c in calls if c[:3] == ['flutter', 'build', 'apk'])
        self.assertIn('--debug', build)
        self.assertIn('--dart-define=API_BASE_URL=http://127.0.0.1:8080', build)
        for serial in ('emulator-5554', 'usb-phone'):
            self.assertIn(['adb', '-s', serial, 'reverse', 'tcp:8080', 'tcp:8080'], calls)
        installs = [c for c in calls if c[0] == 'adb' and 'install' in c]
        self.assertTrue(all(c[-1].endswith('/app-debug.apk') for c in installs))
        self.assertFalse(any('ping' in c for c in calls))

    def test_hosted_android_keeps_release_and_no_reverse(self):
        for environment in ('qa', 'prod'):
            with self.subTest(environment=environment):
                self.log.unlink(missing_ok=True)
                result, calls = self.run_installer('android', environment)
                self.assertEqual(result.returncode, 0, result.stderr)
                build = next(c for c in calls if c[:3] == ['flutter', 'build', 'apk'])
                self.assertIn('--release', build)
                if environment == 'qa':
                    self.assertIn('--dart-define=BINGO_ENVIRONMENT=qa', build)
                self.assertFalse(any('reverse' in c for c in calls))
                self.assertFalse(any(c[0] == 'curl' for c in calls))

    def test_local_ios_simulator(self):
        result, calls = self.run_installer('ios', 'dev')
        self.assertEqual(result.returncode, 0, result.stderr)
        build = next(c for c in calls if c[:3] == ['flutter', 'build', 'ios'])
        self.assertIn('--simulator', build)
        self.assertIn('--debug', build)
        self.assertIn('--dart-define=API_BASE_URL=http://192.168.1.50:8080', build)

    def test_both_local_uses_detected_lan_ip_for_all_device_builds(self):
        result, calls = self.run_installer(
            'both', 'dev', INSTALLER_TEST_IPHONE='1')
        self.assertEqual(result.returncode, 0, result.stderr)
        builds = [call for call in calls if call[:2] == ['flutter', 'build']]
        self.assertEqual(len(builds), 3)
        for build in builds:
            self.assertIn(
                '--dart-define=API_BASE_URL=http://192.168.1.50:8080', build)

    def test_physical_iphone_rejects_loopback_url(self):
        result, calls = self.run_installer(
            'ios-physical', 'dev', INSTALLER_TEST_IPHONE='1',
            LOCAL_API_BASE_URL='http://127.0.0.1:8080')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Physical iPhones cannot reach', result.stderr)
        self.assertFalse(any(c[:2] == ['flutter', 'build'] for c in calls))

    def test_missing_lan_ip_fails_before_build(self):
        result, calls = self.run_installer(
            'android', 'dev', INSTALLER_TEST_NO_LAN_IP='1')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Could not detect a private LAN IPv4 address', result.stderr)
        self.assertFalse(any(c[:2] == ['flutter', 'build'] for c in calls))

    def test_physical_iphone_lan_uses_explicit_local_profile(self):
        result, calls = self.run_installer('ios-physical', 'dev', INSTALLER_TEST_IPHONE='1',
                                           LOCAL_API_BASE_URL='http://192.168.1.20:8080')
        self.assertEqual(result.returncode, 0, result.stderr)
        build = next(c for c in calls if c[:3] == ['flutter', 'build', 'ios'])
        self.assertIn('--profile', build)
        self.assertIn('--dart-define=BINGO_LOCAL_DEVELOPMENT=true', build)
        self.assertNotIn('--simulator', build)
        self.assertIn('--dart-define=API_BASE_URL=http://192.168.1.20:8080', build)

    def test_hosted_physical_iphone_keeps_release_without_local_override(self):
        for environment in ('qa', 'prod'):
            with self.subTest(environment=environment):
                self.log.unlink(missing_ok=True)
                result, calls = self.run_installer(
                    'ios-physical', environment, INSTALLER_TEST_IPHONE='1')
                self.assertEqual(result.returncode, 0, result.stderr)
                build = next(c for c in calls if c[:3] == ['flutter', 'build', 'ios'])
                self.assertIn('--release', build)
                self.assertFalse(any('BINGO_LOCAL_DEVELOPMENT' in arg for arg in build))
                if environment == 'qa':
                    self.assertIn('--dart-define=API_BASE_URL=https://api.test.bingo.bakaroo.com', build)
                else:
                    config_arg = next(arg for arg in build if arg.startswith('--dart-define-from-file='))
                    self.assertEqual(Path(config_arg.split('=', 1)[1]),
                                     self.root / 'deployment/mobile/production.json')

    def test_invalid_local_origin_fails_before_build(self):
        for url in ('https://api.bingo.bakaroo.com', 'http://localhost:8080/api', 'http://root:root@localhost:8080'):
            with self.subTest(url=url):
                result, calls = self.run_installer('android', 'dev', LOCAL_API_BASE_URL=url)
                self.assertNotEqual(result.returncode, 0)
                self.assertFalse(any(c[:2] == ['flutter', 'build'] for c in calls))

    def test_unhealthy_backend_fails_before_installing(self):
        result, calls = self.run_installer('android', 'dev', INSTALLER_TEST_UNHEALTHY='1')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Local backend is not healthy', result.stderr)
        self.assertFalse(any(c[:2] == ['flutter', 'build'] for c in calls))


if __name__ == '__main__':
    unittest.main()
