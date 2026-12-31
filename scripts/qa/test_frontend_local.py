"""Exercise preview launchers with a fake npm; never call a deployed API."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]


class FrontendLocalTest(unittest.TestCase):
    def test_environment_origins_and_outputs_are_isolated(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            for name in ('frontend-local.sh', 'deployment/admin/build-admin.sh', 'deployment/lib/common.sh'):
                destination = root / name
                destination.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(ROOT / name, destination)
            (root / 'bingo-admin').mkdir()
            (root / 'bin').mkdir()
            if os.name == 'nt':
                python3 = root / 'bin/python3'
                python3.write_text('#!/usr/bin/env bash\nexec python "$@"\n')
                python3.chmod(0o755)
            npm = root / 'bin/npm'
            npm.write_text('''#!/usr/bin/env python3
import json, os, pathlib, sys
args = sys.argv[1:]
if args[:2] == ['run', 'build']:
    out = pathlib.Path(args[args.index('--outDir') + 1])
    out.mkdir(parents=True, exist_ok=True)
    (out / 'index.html').write_text(os.environ['VITE_API_BASE_URL'])
if args[:2] == ['run', 'preview']:
    out = pathlib.Path(args[args.index('--outDir') + 1])
    record = {'args': args, 'target': os.environ['ADMIN_PREVIEW_API_TARGET'],
              'bundleOrigin': (out / 'index.html').read_text(), 'output': str(out)}
    with open(os.environ['PREVIEW_TEST_LOG'], 'a') as log:
        log.write(json.dumps(record) + '\\n')
''')
            npm.chmod(0o755)
            log = root / 'previews.jsonl'
            env = {**os.environ, 'PATH': str(root / 'bin') + os.pathsep + os.environ['PATH'],
                   'PREVIEW_TEST_LOG': str(log), 'TMPDIR': str(root)}
            # Two QA runs also ensure one invocation cannot reuse another's files.
            for mode in ('qa', 'prod', 'qa'):
                result = subprocess.run([shutil.which('bash') or 'bash', str(root / 'frontend-local.sh'), mode],
                                        env=env, capture_output=True, text=True)
                self.assertEqual(0, result.returncode, result.stdout + result.stderr)
            invalid = subprocess.run([shutil.which('bash') or 'bash', str(root / 'frontend-local.sh'), 'test'],
                                     env=env, capture_output=True, text=True)
            self.assertEqual(64, invalid.returncode)
            records = [json.loads(line) for line in log.read_text().splitlines()]
            self.assertEqual(3, len({record['output'] for record in records}))
            for record, mode, port in zip(records, ('qa', 'prod', 'qa'), (4273, 4274, 4273)):
                self.assertEqual(f'http://127.0.0.1:{port}', record['bundleOrigin'])
                self.assertEqual('https://api.test.bingo.bakaroo.com' if mode == 'qa'
                                 else 'https://api.bingo.bakaroo.com', record['target'])
                args = record['args']
                self.assertEqual(str(port), args[args.index('--port') + 1])
                self.assertEqual('127.0.0.1', args[args.index('--host') + 1])
                self.assertIn('--strictPort', args)
                self.assertEqual('preview-local.config.ts', args[args.index('--config') + 1])
                self.assertFalse(Path(record['output']).exists(), 'Temporary output must be cleaned up')


if __name__ == '__main__':
    unittest.main()
