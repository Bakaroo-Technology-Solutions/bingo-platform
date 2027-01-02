import importlib.util
import base64
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

AWS = Path(__file__).resolve().parents[1]
ROOT = AWS.parents[1]
BACKEND_DEPLOY = AWS / 'deploy-backend.sh'
spec = importlib.util.spec_from_file_location('changes', AWS / 'detect-deployment-changes.py')
changes = importlib.util.module_from_spec(spec)
spec.loader.exec_module(changes)
db_spec = importlib.util.spec_from_file_location('test_database', AWS / 'verify-test-database.py')
test_database = importlib.util.module_from_spec(db_spec)
db_spec.loader.exec_module(test_database)
BASH = str(Path('C:/Program Files/Git/bin/bash.exe')) if Path('C:/Program Files/Git/bin/bash.exe').exists() else 'bash'


class ChangeSelectionTest(unittest.TestCase):
    def test_independent_applications(self):
        for folder, expected in [
            ('bingo-backend', 'backend'),
            ('bingo-admin', 'admin'),
            ('bingo-website', 'website'),
        ]:
            with self.subTest(folder=folder):
                path = folder + ('/src/main/java/com/example/App.java' if folder == 'bingo-backend' else '/src/app.tsx')
                self.assertEqual(changes.affected([path]), {expected})

    def test_deployment_mechanics_do_not_deploy_application_payloads(self):
        self.assertEqual(changes.affected(['deployment/aws/deploy-backend.sh']), set())
        self.assertEqual(changes.affected(['deployment/aws/deploy-frontend.sh']), set())
        self.assertEqual(changes.affected(['.github/workflows/deploy.yml']), set())

    def test_docs_and_mobile_do_not_deploy(self):
        self.assertEqual(changes.affected([
            'docs/setup.md', 'bingo-admin/README.md', 'bingo-admin/src/components/StatusState.test.tsx',
            'bingo-website/scripts/validate-links.ts', 'bingo-player/lib/main.dart',
        ]), set())

    def test_application_payload_changes_select_only_the_affected_app(self):
        self.assertEqual(changes.affected([
            'bingo-backend/src/main/java/com/example/Application.java',
            'bingo-admin/src/features/games/GamePage.tsx',
            'bingo-website/src/pages/download.astro',
        ]), {'backend', 'admin', 'website'})

    def test_git_diff_includes_deleted_and_renamed_application_files(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            def git(*args):
                subprocess.run(['git', *args], cwd=root, check=True, capture_output=True)
            git('init')
            git('config', 'user.email', 'test@example.invalid')
            git('config', 'user.name', 'Test')
            (root / 'bingo-admin/src').mkdir(parents=True)
            source = root / 'bingo-admin/src/old.tsx'
            source.write_text('old')
            git('add', '.')
            git('commit', '-m', 'Initial')
            (root / 'bingo-backend/src/main/java/com/example').mkdir(parents=True)
            source.rename(root / 'bingo-backend/src/main/java/com/example/new.java')
            git('add', '-A')
            git('commit', '-m', 'Move')
            output = root / 'outputs'
            subprocess.run([sys.executable, str(AWS / 'detect-deployment-changes.py')], cwd=root,
                           env=dict(os.environ, GITHUB_OUTPUT=str(output)), check=True, capture_output=True)
            self.assertIn('backend=true', output.read_text())
            self.assertIn('admin=true', output.read_text())
            self.assertIn('website=false', output.read_text())

    def test_push_diff_covers_every_commit_in_the_pushed_range(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            def git(*args):
                return subprocess.run(['git', *args], cwd=root, check=True, capture_output=True, text=True)
            git('init')
            git('config', 'user.email', 'test@example.invalid')
            git('config', 'user.name', 'Test')
            (root / 'README.md').write_text('base')
            git('add', '.')
            git('commit', '-m', 'Initial')
            before = git('rev-parse', 'HEAD').stdout.strip()
            (root / 'bingo-admin/src').mkdir(parents=True)
            (root / 'bingo-admin/src/app.tsx').write_text('admin')
            git('add', '.')
            git('commit', '-m', 'Admin')
            (root / 'bingo-backend/src/main/java/com/example').mkdir(parents=True)
            (root / 'bingo-backend/src/main/java/com/example/App.java').write_text('backend')
            git('add', '.')
            git('commit', '-m', 'Backend')
            head = git('rev-parse', 'HEAD').stdout.strip()
            output = root / 'outputs'
            subprocess.run([sys.executable, str(AWS / 'detect-deployment-changes.py')], cwd=root,
                           env=dict(os.environ, GITHUB_OUTPUT=str(output), GITHUB_EVENT_BEFORE=before, GITHUB_SHA=head),
                           check=True, capture_output=True)
            self.assertIn('admin=true', output.read_text())
            self.assertIn('backend=true', output.read_text())
            self.assertIn('website=false', output.read_text())

    def test_manual_targets_do_not_need_git_history(self):
        for target, selected in [
            ('all', {'backend', 'admin', 'website'}),
            ('backend', {'backend'}),
            ('frontend', {'admin', 'website'}),
            ('admin', {'admin'}),
            ('website', {'website'}),
        ]:
            with self.subTest(target=target), tempfile.TemporaryDirectory() as directory:
                output = Path(directory) / 'outputs'
                subprocess.run([sys.executable, str(AWS / 'detect-deployment-changes.py'), '--target', target],
                               cwd=directory, env=dict(os.environ, GITHUB_OUTPUT=str(output)),
                               check=True, capture_output=True)
                for app in ['backend', 'admin', 'website']:
                    self.assertIn(f'{app}={str(app in selected).lower()}', output.read_text())


@unittest.skipIf(os.name == 'nt', 'Requires a POSIX shell and PATH semantics')
class FrontendDeploymentTest(unittest.TestCase):
    def test_only_selected_frontends_are_required_and_uploaded(self):
        for target, apps in [('admin', ['admin']), ('website', ['website']), ('all', ['admin', 'website'])]:
                with self.subTest(target=target), tempfile.TemporaryDirectory() as directory:
                    root = Path(directory)
                    deploy = root / 'deployment/aws'
                    deploy.mkdir(parents=True)
                    (root / 'deployment/lib').mkdir(parents=True)
                    shutil.copy(ROOT / 'deployment/lib/pinned-ssh-host.sh', root / 'deployment/lib')
                    host_private = root / 'test-host-key'
                    subprocess.run(['ssh-keygen', '-q', '-t', 'ed25519', '-N', '', '-f', str(host_private)], check=True)
                    host_public = Path(str(host_private) + '.pub').read_text().strip()
                    shutil.copy(AWS / 'deploy-frontend.sh', deploy)
                    for app in apps:
                        dist = root / f'bingo-{app}/dist'
                        dist.mkdir(parents=True)
                        (dist / 'index.html').write_text('test')
                    binaries = root / 'bin'
                    binaries.mkdir()
                    log = root / 'commands'
                    for command in ['ssh', 'scp', 'curl']:
                        script = binaries / command
                        script.write_text('''#!/bin/bash
printf '%s %s\\n' "$(basename "$0")" "$*" >> "$DEPLOY_TEST_LOG"
case "$(basename "$0")" in
 ssh) if [[ "$*" == *mktemp* ]]; then echo /home/deploy/.cache/bingo-deploy/frontend.ABCDEFGH; else cat >/dev/null; fi ;;
 curl) echo '{"status":"UP"}' ;;
esac
''')
                        script.chmod(0o755)
                    env = dict(os.environ, PATH=str(binaries).replace('\\', '/') + ':' + os.environ['PATH'].replace(';', ':'),
                               DEPLOY_TEST_LOG=str(log), SERVER='test@example.invalid', SSH_KEY='/unused',
                               DEPLOY_SSH_HOST_KEY=host_public,
                               DEPLOY_ENVIRONMENT='qa',
                               VITE_API_BASE_URL='https://api.example.invalid')
                    if 'admin' in apps: env['ADMIN_PUBLIC_URL'] = 'https://admin.example.invalid'
                    if 'website' in apps: env['PUBLIC_SITE_URL'] = 'https://site.example.invalid'
                    deployed = subprocess.run([BASH, str(deploy / 'deploy-frontend.sh'), target], env=env,
                                              capture_output=True, text=True)
                    self.assertEqual(deployed.returncode, 0, deployed.stderr)
                    uploaded = [line for line in log.read_text().splitlines() if line.startswith('scp ')]
                    self.assertEqual(len(uploaded), len(apps))
                    for app in apps:
                        self.assertTrue(any(f'bingo-{app}/dist' in line for line in uploaded))
                    self.assertIn(
                        "sudo -n bash -s -- '/home/deploy/.cache/bingo-deploy/frontend.ABCDEFGH' 'qa' "
                        + ' '.join(apps),
                        log.read_text(),
                    )

    def test_http_is_rejected_for_test_and_production_deployments(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            deploy = root / 'deployment/aws'
            deploy.mkdir(parents=True)
            (root / 'deployment/lib').mkdir(parents=True)
            shutil.copy(ROOT / 'deployment/lib/pinned-ssh-host.sh', root / 'deployment/lib')
            host_private = root / 'test-host-key'
            subprocess.run(['ssh-keygen', '-q', '-t', 'ed25519', '-N', '', '-f', str(host_private)], check=True)
            host_public = Path(str(host_private) + '.pub').read_text().strip()
            script = shutil.copy(AWS / 'deploy-frontend.sh', deploy)
            for environment in ('qa', 'prod'):
                result = subprocess.run(
                    [BASH, str(script), 'admin'],
                    env=dict(os.environ, SERVER='test@example.invalid', SSH_KEY='/unused',
                             DEPLOY_SSH_HOST_KEY=host_public,
                             DEPLOY_ENVIRONMENT=environment,
                             VITE_API_BASE_URL='http://api.example.invalid',
                             ADMIN_PUBLIC_URL='http://admin.example.invalid'),
                    capture_output=True, text=True,
                )
                self.assertNotEqual(result.returncode, 0)
                self.assertIn('URL must use HTTPS', result.stderr)


class DeploymentUrlValidationTest(unittest.TestCase):
    @staticmethod
    def bash_environment():
        environment = os.environ.copy()
        git_bin = Path('C:/Program Files/Git/usr/bin')
        if os.name == 'nt' and git_bin.is_dir():
            environment['PATH'] = str(git_bin) + os.pathsep + environment.get('PATH', '')
        return environment

    def test_deployment_environment_must_be_explicit_before_any_connection(self):
        environment = {key: value for key, value in self.bash_environment().items() if key != 'DEPLOY_ENVIRONMENT'}
        bash = Path('C:/Program Files/Git/usr/bin/bash.exe')
        bash = str(bash) if bash.exists() else 'bash'
        for command in (
            [sys.executable, str(AWS / 'validate-config.py')],
            [bash, str(AWS / 'deploy-backend.sh')],
            [bash, str(AWS / 'deploy-frontend.sh')],
        ):
            result = subprocess.run(command, env=environment, capture_output=True, text=True)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn('DEPLOY_ENVIRONMENT', result.stderr)

    def test_hosted_test_backend_is_blocked_before_any_connection(self):
        bash = Path('C:/Program Files/Git/usr/bin/bash.exe')
        bash = str(bash) if bash.exists() else 'bash'
        result = subprocess.run(
            [bash, str(AWS / 'deploy-backend.sh')],
            env={**self.bash_environment(), 'DEPLOY_ENVIRONMENT': 'qa', 'DEPLOY_REUSE_REMOTE_ENV': 'true'},
            capture_output=True, text=True,
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('disabled until it uses an isolated qa profile', result.stderr)

    def test_legacy_selector_is_rejected_before_any_connection(self):
        bash = Path('C:/Program Files/Git/usr/bin/bash.exe')
        bash = str(bash) if bash.exists() else 'bash'
        environment = {**self.bash_environment(), 'DEPLOY_ENVIRONMENT': 'test', 'DEPLOY_REUSE_REMOTE_ENV': 'true'}
        for command in (
            [sys.executable, str(AWS / 'validate-config.py')],
            [bash, str(AWS / 'deploy-backend.sh')],
            [bash, str(AWS / 'deploy-frontend.sh')],
        ):
            result = subprocess.run(command, env=environment, capture_output=True, text=True)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn('DEPLOY_ENVIRONMENT', result.stderr)

    def test_qa_frontend_rejects_production_hosts_before_any_connection(self):
        bash = Path('C:/Program Files/Git/usr/bin/bash.exe')
        bash = str(bash) if bash.exists() else 'bash'
        with tempfile.TemporaryDirectory() as directory:
            shim = Path(directory) / 'python3'
            shim.write_text('#!/usr/bin/env bash\nexec "' + sys.executable.replace('\\', '/') + '" "$@"\n')
            shim.chmod(0o755)
            environment = self.bash_environment()
            environment['PATH'] = directory + os.pathsep + environment['PATH']
            result = subprocess.run(
                [bash, str(AWS / 'deploy-frontend.sh'), 'admin'],
                env={**environment, 'DEPLOY_ENVIRONMENT': 'qa', 'SERVER': 'unused',
                     'SSH_KEY': 'unused', 'VITE_API_BASE_URL': 'https://api.bingo.bakaroo.com',
                     'ADMIN_PUBLIC_URL': 'https://admin.test.bingo.bakaroo.com'},
                capture_output=True, text=True,
            )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('cannot contact production endpoints', result.stderr)

    def test_payout_enablement_is_not_a_deployment_requirement(self):
        inherited_env = {key: value for key, value in os.environ.items()
                         if key != 'APP_GAME_PAYOUTS_ENABLED'}
        common = {
            'APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT': '10000.00',
            'APP_WALLET_WITHDRAWAL_MINIMUM_AMOUNT': '10.00',
            'APP_WALLET_WITHDRAWAL_MAXIMUM_AMOUNT': '5000.00',
            'BINGO_DEPOSIT_BANK_ENCRYPTION_KEY': base64.b64encode(b'0123456789abcdef0123456789abcdef').decode(),
            'MYSQL_SSL_MODE': 'VERIFY_IDENTITY',
            'MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL': 'false',
            'VITE_API_BASE_URL': 'https://api.bingo.bakaroo.com',
            'ADMIN_PUBLIC_URL': 'https://admin.bingo.bakaroo.com',
            'PUBLIC_SITE_URL': 'https://bingo.bakaroo.com',
            'PUBLIC_SITE_INDEXABLE': 'true',
            'CORS_ALLOWED_ORIGINS': 'https://admin.bingo.bakaroo.com,https://bingo.bakaroo.com',
            'WEBSOCKET_ALLOWED_ORIGINS': 'https://admin.bingo.bakaroo.com,https://bingo.bakaroo.com',
            'ADMIN_ACCOUNT_ACTIVATION_URL': 'https://admin.bingo.bakaroo.com/activate-account',
            'APP_EMAIL_PROVIDER': 'smtp',
            'SPRING_MAIL_USERNAME': 'test@example.invalid',
            'ADMIN_BOOTSTRAP_EMAILS': '',
        }
        for minimum, maximum in [('', '5000.00'), ('10.001', '5000.00'), ('20.00', '10.00')]:
            invalid_policy = subprocess.run([sys.executable, str(AWS / 'validate-config.py')],
                env={**inherited_env, **common, 'DEPLOY_ENVIRONMENT': 'prod',
                     'APP_WALLET_WITHDRAWAL_MINIMUM_AMOUNT': minimum,
                     'APP_WALLET_WITHDRAWAL_MAXIMUM_AMOUNT': maximum}, capture_output=True, text=True)
            self.assertNotEqual(invalid_policy.returncode, 0)
            self.assertIn(
                'APP_WALLET_WITHDRAWAL_MINIMUM_AMOUNT and APP_WALLET_WITHDRAWAL_MAXIMUM_AMOUNT policy values',
                invalid_policy.stderr,
            )
        production = subprocess.run([sys.executable, str(AWS / 'validate-config.py')],
                                     env={**inherited_env, **common, 'DEPLOY_ENVIRONMENT': 'prod'}, capture_output=True, text=True)
        self.assertEqual(production.returncode, 0, production.stderr)
        for value in ['', '0', '-1', '10000.001', '100000000000000000.00']:
            invalid_deposit_limit = subprocess.run(
                [sys.executable, str(AWS / 'validate-config.py')],
                env={**inherited_env, **common, 'DEPLOY_ENVIRONMENT': 'prod',
                     'APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT': value},
                capture_output=True, text=True)
            self.assertNotEqual(invalid_deposit_limit.returncode, 0)
            self.assertIn('valid APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT', invalid_deposit_limit.stderr)

        test_env = {**inherited_env, **common, 'DEPLOY_ENVIRONMENT': 'qa',
                    'VITE_API_BASE_URL': 'https://api.test.bingo.bakaroo.com',
                    'ADMIN_PUBLIC_URL': 'https://admin.test.bingo.bakaroo.com',
                    'PUBLIC_SITE_URL': 'https://test.bingo.bakaroo.com',
                    'CORS_ALLOWED_ORIGINS': 'https://admin.test.bingo.bakaroo.com,https://test.bingo.bakaroo.com',
                    'WEBSOCKET_ALLOWED_ORIGINS': 'https://admin.test.bingo.bakaroo.com,https://test.bingo.bakaroo.com',
                    'ADMIN_ACCOUNT_ACTIVATION_URL': 'https://admin.test.bingo.bakaroo.com/activate-account'}
        test_result = subprocess.run([sys.executable, str(AWS / 'validate-config.py')],
                                     env=test_env, capture_output=True, text=True)
        self.assertEqual(test_result.returncode, 0, test_result.stderr)

    def test_database_tls_settings_must_be_explicit_and_environment_appropriate(self):
        base = {
            'DEPLOY_ENVIRONMENT': 'qa',
            'MYSQL_SSL_MODE': 'VERIFY_IDENTITY',
            'MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL': 'false',
        }
        for changes, expected_error in [
            ({'MYSQL_SSL_MODE': ''}, 'MYSQL_SSL_MODE must be explicitly set'),
            ({'MYSQL_SSL_MODE': 'DISABLED'}, 'MYSQL_SSL_MODE must be explicitly set'),
            ({'MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL': ''}, 'MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL must be explicitly set'),
            ({'MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL': 'true'}, 'MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL must be explicitly set'),
        ]:
            with self.subTest(changes=changes):
                result = subprocess.run(
                    [sys.executable, str(AWS / 'validate-config.py')],
                    env={**os.environ, **base, **changes}, capture_output=True, text=True,
                )
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(expected_error, result.stderr)

    def test_test_environment_origins_require_https(self):
        base_env = {
            'BINGO_DEPOSIT_BANK_ENCRYPTION_KEY': base64.b64encode(b'0123456789abcdef0123456789abcdef').decode(),
            'MYSQL_SSL_MODE': 'VERIFY_IDENTITY',
            'MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL': 'false',
            'VITE_API_BASE_URL': 'https://api.test.bingo.bakaroo.com',
            'ADMIN_PUBLIC_URL': 'https://admin.test.bingo.bakaroo.com',
            'PUBLIC_SITE_URL': 'https://test.bingo.bakaroo.com',
            'PUBLIC_SITE_INDEXABLE': 'false',
            'CORS_ALLOWED_ORIGINS': 'https://admin.test.bingo.bakaroo.com,https://test.bingo.bakaroo.com',
            'WEBSOCKET_ALLOWED_ORIGINS': 'https://admin.test.bingo.bakaroo.com,https://test.bingo.bakaroo.com',
            'ADMIN_ACCOUNT_ACTIVATION_URL': 'https://admin.test.bingo.bakaroo.com/activate-account',
            'APP_EMAIL_PROVIDER': 'smtp',
            'SPRING_MAIL_USERNAME': 'test@example.invalid',
            'ADMIN_BOOTSTRAP_EMAILS': '',
        }
        test_result = subprocess.run(
            [sys.executable, str(AWS / 'validate-config.py')],
            env=dict(os.environ, **base_env, DEPLOY_ENVIRONMENT='qa'),
            capture_output=True, text=True,
        )
        self.assertEqual(test_result.returncode, 0, test_result.stderr)

        http_test_env = {
            **base_env,
            'VITE_API_BASE_URL': 'http://api.test.bingo.bakaroo.com',
            'ADMIN_PUBLIC_URL': 'http://admin.test.bingo.bakaroo.com',
            'PUBLIC_SITE_URL': 'http://test.bingo.bakaroo.com',
            'CORS_ALLOWED_ORIGINS': 'http://admin.test.bingo.bakaroo.com,http://test.bingo.bakaroo.com',
            'WEBSOCKET_ALLOWED_ORIGINS': 'http://admin.test.bingo.bakaroo.com,http://test.bingo.bakaroo.com',
            'ADMIN_ACCOUNT_ACTIVATION_URL': 'http://admin.test.bingo.bakaroo.com/activate-account',
        }
        http_test_result = subprocess.run(
            [sys.executable, str(AWS / 'validate-config.py')],
            env=dict(os.environ, **http_test_env, DEPLOY_ENVIRONMENT='qa'),
            capture_output=True, text=True,
        )
        self.assertNotEqual(http_test_result.returncode, 0)
        self.assertIn('must be a public HTTPS origin', http_test_result.stderr)

        wrong_environment = {
            **base_env,
            'VITE_API_BASE_URL': 'https://api.bingo.bakaroo.com',
            'ADMIN_PUBLIC_URL': 'https://admin.bingo.bakaroo.com',
            'PUBLIC_SITE_URL': 'https://bingo.bakaroo.com',
            'CORS_ALLOWED_ORIGINS': 'https://admin.bingo.bakaroo.com,https://bingo.bakaroo.com',
            'WEBSOCKET_ALLOWED_ORIGINS': 'https://admin.bingo.bakaroo.com,https://bingo.bakaroo.com',
            'ADMIN_ACCOUNT_ACTIVATION_URL': 'https://admin.bingo.bakaroo.com/activate-account',
        }
        wrong_environment_result = subprocess.run(
            [sys.executable, str(AWS / 'validate-config.py')],
            env=dict(os.environ, **wrong_environment, DEPLOY_ENVIRONMENT='qa'),
            capture_output=True, text=True,
        )
        self.assertNotEqual(wrong_environment_result.returncode, 0)
        self.assertIn('do not match DEPLOY_ENVIRONMENT', wrong_environment_result.stderr)

        production_result = subprocess.run(
            [sys.executable, str(AWS / 'validate-config.py')],
            env=dict(os.environ, **base_env, DEPLOY_ENVIRONMENT='prod'),
            capture_output=True, text=True,
        )
        self.assertNotEqual(production_result.returncode, 0)

    def test_email_provider_must_be_explicit_and_graph_aliases_are_rejected(self):
        base_env = {
            'BINGO_DEPOSIT_BANK_ENCRYPTION_KEY': base64.b64encode(b'0123456789abcdef0123456789abcdef').decode(),
            'DEPLOY_ENVIRONMENT': 'qa',
            'MYSQL_SSL_MODE': 'VERIFY_IDENTITY',
            'MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL': 'false',
            'VITE_API_BASE_URL': 'https://api.test.bingo.bakaroo.com',
            'ADMIN_PUBLIC_URL': 'https://admin.test.bingo.bakaroo.com',
            'PUBLIC_SITE_URL': 'https://test.bingo.bakaroo.com',
            'PUBLIC_SITE_INDEXABLE': 'false',
            'CORS_ALLOWED_ORIGINS': 'https://admin.test.bingo.bakaroo.com,https://test.bingo.bakaroo.com',
            'WEBSOCKET_ALLOWED_ORIGINS': 'https://admin.test.bingo.bakaroo.com,https://test.bingo.bakaroo.com',
            'ADMIN_ACCOUNT_ACTIVATION_URL': 'https://admin.test.bingo.bakaroo.com/activate-account',
            'ADMIN_BOOTSTRAP_EMAILS': '',
        }
        missing_provider = subprocess.run(
            [sys.executable, str(AWS / 'validate-config.py')],
            env=dict(os.environ, **base_env),
            capture_output=True, text=True,
        )
        self.assertNotEqual(missing_provider.returncode, 0)
        self.assertIn('APP_EMAIL_PROVIDER must be explicitly set', missing_provider.stderr)

        legacy_graph = {
            **base_env,
            'APP_EMAIL_PROVIDER': 'graph',
            'APP_EMAIL_FROM': 'sender@example.invalid',
            'GRAPH_TENANT_ID': 'tenant',
            'GRAPH_CLIENT_ID': 'client',
            'GRAPH_CLIENT_SECRET': 'secret',
        }
        graph_result = subprocess.run(
            [sys.executable, str(AWS / 'validate-config.py')],
            env=dict(os.environ, **legacy_graph),
            capture_output=True, text=True,
        )
        self.assertNotEqual(graph_result.returncode, 0)
        self.assertIn('MICROSOFT_GRAPH_TENANT_ID is required', graph_result.stderr)

    def test_initial_admin_bootstrap_is_explicit_and_independently_authorized(self):
        base_env = {
            'DEPLOY_ENVIRONMENT': 'prod',
            'APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT': '10000.00',
            'APP_WALLET_WITHDRAWAL_MINIMUM_AMOUNT': '10.00',
            'APP_WALLET_WITHDRAWAL_MAXIMUM_AMOUNT': '5000.00',
            'BINGO_DEPOSIT_BANK_ENCRYPTION_KEY': base64.b64encode(b'0123456789abcdef0123456789abcdef').decode(),
            'MYSQL_SSL_MODE': 'VERIFY_IDENTITY',
            'MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL': 'false',
            'VITE_API_BASE_URL': 'https://api.bingo.bakaroo.com',
            'ADMIN_PUBLIC_URL': 'https://admin.bingo.bakaroo.com',
            'PUBLIC_SITE_URL': 'https://bingo.bakaroo.com',
            'PUBLIC_SITE_INDEXABLE': 'true',
            'CORS_ALLOWED_ORIGINS': 'https://admin.bingo.bakaroo.com,https://bingo.bakaroo.com',
            'WEBSOCKET_ALLOWED_ORIGINS': 'https://admin.bingo.bakaroo.com,https://bingo.bakaroo.com',
            'ADMIN_ACCOUNT_ACTIVATION_URL': 'https://admin.bingo.bakaroo.com/activate-account',
            'APP_EMAIL_PROVIDER': 'smtp',
            'SPRING_MAIL_USERNAME': 'admin@example.invalid',
            'ADMIN_BOOTSTRAP_EMAILS': 'first@example.invalid',
            'ADMIN_INITIAL_BOOTSTRAP_ENABLED': 'true',
            'ADMIN_BOOTSTRAP_OPERATOR': 'deployment-operator',
            'ADMIN_BOOTSTRAP_APPROVER': 'security-approver',
            'ADMIN_BOOTSTRAP_IDENTITY_VERIFICATION_REFERENCE': 'IDV-001',
            'ADMIN_BOOTSTRAP_APPROVAL_REFERENCE': 'CHG-001',
        }
        success = subprocess.run(
            [sys.executable, str(AWS / 'validate-config.py')],
            env=dict(os.environ, **base_env),
            capture_output=True, text=True,
        )
        self.assertEqual(success.returncode, 0, success.stderr)

        ordinary_restart = {
            **base_env,
            'ADMIN_INITIAL_BOOTSTRAP_ENABLED': 'false',
            'ADMIN_BOOTSTRAP_EMAILS': '',
        }
        ordinary_result = subprocess.run(
            [sys.executable, str(AWS / 'validate-config.py')],
            env=dict(os.environ, **ordinary_restart),
            capture_output=True, text=True,
        )
        self.assertEqual(ordinary_result.returncode, 0, ordinary_result.stderr)

        missing_emails = {**base_env, 'ADMIN_BOOTSTRAP_EMAILS': ''}
        missing_result = subprocess.run(
            [sys.executable, str(AWS / 'validate-config.py')],
            env=dict(os.environ, **missing_emails),
            capture_output=True, text=True,
        )
        self.assertNotEqual(missing_result.returncode, 0)
        self.assertIn('requires one or two distinct valid ADMIN_BOOTSTRAP_EMAILS', missing_result.stderr)

        invalid_emails = {**base_env, 'ADMIN_BOOTSTRAP_EMAILS': 'valid@example.invalid,bad-address'}
        invalid_result = subprocess.run(
            [sys.executable, str(AWS / 'validate-config.py')],
            env=dict(os.environ, **invalid_emails),
            capture_output=True, text=True,
        )
        self.assertNotEqual(invalid_result.returncode, 0)
        self.assertIn('one or two distinct valid ADMIN_BOOTSTRAP_EMAILS', invalid_result.stderr)

        multiple_emails = {
            **base_env,
            'ADMIN_BOOTSTRAP_EMAILS': 'first@example.invalid,second@example.invalid',
        }
        multiple_result = subprocess.run(
            [sys.executable, str(AWS / 'validate-config.py')],
            env=dict(os.environ, **multiple_emails),
            capture_output=True, text=True,
        )
        self.assertEqual(multiple_result.returncode, 0, multiple_result.stderr)

        same_operators = {
            **base_env,
            'ADMIN_BOOTSTRAP_APPROVER': 'DEPLOYMENT-OPERATOR',
        }
        same_result = subprocess.run(
            [sys.executable, str(AWS / 'validate-config.py')],
            env=dict(os.environ, **same_operators),
            capture_output=True, text=True,
        )
        self.assertNotEqual(same_result.returncode, 0)

        test_environment = {
            **base_env,
            'DEPLOY_ENVIRONMENT': 'qa',
            'VITE_API_BASE_URL': 'https://api.test.bingo.bakaroo.com',
            'ADMIN_PUBLIC_URL': 'https://admin.test.bingo.bakaroo.com',
            'PUBLIC_SITE_URL': 'https://test.bingo.bakaroo.com',
            'PUBLIC_SITE_INDEXABLE': 'false',
            'CORS_ALLOWED_ORIGINS': 'https://admin.test.bingo.bakaroo.com,https://test.bingo.bakaroo.com',
            'WEBSOCKET_ALLOWED_ORIGINS': 'https://admin.test.bingo.bakaroo.com,https://test.bingo.bakaroo.com',
            'ADMIN_ACCOUNT_ACTIVATION_URL': 'https://admin.test.bingo.bakaroo.com/activate-account',
            'ADMIN_INITIAL_BOOTSTRAP_ENABLED': 'false',
            'ADMIN_BOOTSTRAP_EMAILS': '',
        }
        test_result = subprocess.run(
            [sys.executable, str(AWS / 'validate-config.py')],
            env=dict(os.environ, **test_environment),
            capture_output=True, text=True,
        )
        self.assertEqual(test_result.returncode, 0, test_result.stderr)
        test_bootstrap = {
            **test_environment,
            'ADMIN_INITIAL_BOOTSTRAP_ENABLED': 'true',
            'ADMIN_BOOTSTRAP_EMAILS': 'first@example.invalid,second@example.invalid',
        }
        test_bootstrap_result = subprocess.run(
            [sys.executable, str(AWS / 'validate-config.py')],
            env=dict(os.environ, **test_bootstrap),
            capture_output=True, text=True,
        )
        self.assertNotEqual(test_bootstrap_result.returncode, 0)
        self.assertIn('disabled outside DEPLOY_ENVIRONMENT=prod', test_bootstrap_result.stderr)
        for setting in (
            {'ADMIN_INITIAL_BOOTSTRAP_ENABLED': 'true'},
            {'ADMIN_BOOTSTRAP_RECOVERY_ENABLED': 'true'},
            {'ADMIN_BOOTSTRAP_EMAILS': 'qa-admin@example.invalid'},
        ):
            invalid_test = subprocess.run(
                [sys.executable, str(AWS / 'validate-config.py')],
                env=dict(os.environ, **{**test_environment, **setting}),
                capture_output=True, text=True,
            )
            self.assertNotEqual(invalid_test.returncode, 0)

    def test_bootstrap_invitation_recovery_requires_separate_authorization(self):
        base = {
            'DEPLOY_ENVIRONMENT': 'prod',
            'APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT': '10000.00',
            'APP_WALLET_WITHDRAWAL_MINIMUM_AMOUNT': '10.00',
            'APP_WALLET_WITHDRAWAL_MAXIMUM_AMOUNT': '5000.00',
            'MYSQL_SSL_MODE': 'VERIFY_IDENTITY',
            'MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL': 'false',
            'BINGO_DEPOSIT_BANK_ENCRYPTION_KEY': base64.b64encode(b'0123456789abcdef0123456789abcdef').decode(),
            'VITE_API_BASE_URL': 'https://api.bingo.bakaroo.com',
            'ADMIN_PUBLIC_URL': 'https://admin.bingo.bakaroo.com',
            'PUBLIC_SITE_URL': 'https://bingo.bakaroo.com',
            'PUBLIC_SITE_INDEXABLE': 'true',
            'CORS_ALLOWED_ORIGINS': 'https://admin.bingo.bakaroo.com,https://bingo.bakaroo.com',
            'WEBSOCKET_ALLOWED_ORIGINS': 'https://admin.bingo.bakaroo.com,https://bingo.bakaroo.com',
            'ADMIN_ACCOUNT_ACTIVATION_URL': 'https://admin.bingo.bakaroo.com/activate-account',
            'APP_EMAIL_PROVIDER': 'smtp',
            'SPRING_MAIL_USERNAME': 'admin@example.invalid',
            'ADMIN_BOOTSTRAP_RECOVERY_ENABLED': 'true',
            'ADMIN_BOOTSTRAP_RECOVERY_OPERATOR': 'incident-operator',
            'ADMIN_BOOTSTRAP_RECOVERY_APPROVER': 'independent-approver',
            'ADMIN_BOOTSTRAP_RECOVERY_IDENTITY_VERIFICATION_REFERENCE': 'IDV-RECOVERY-001',
            'ADMIN_BOOTSTRAP_RECOVERY_APPROVAL_REFERENCE': 'INC-RECOVERY-001',
            'ADMIN_BOOTSTRAP_RECOVERY_REASON': 'Expired initial invitation',
        }
        valid = subprocess.run(
            [sys.executable, str(AWS / 'validate-config.py')],
            env=dict(os.environ, **base),
            capture_output=True, text=True,
        )
        self.assertEqual(valid.returncode, 0, valid.stderr)
        for key in (
            'ADMIN_BOOTSTRAP_RECOVERY_OPERATOR',
            'ADMIN_BOOTSTRAP_RECOVERY_APPROVER',
            'ADMIN_BOOTSTRAP_RECOVERY_IDENTITY_VERIFICATION_REFERENCE',
            'ADMIN_BOOTSTRAP_RECOVERY_APPROVAL_REFERENCE',
            'ADMIN_BOOTSTRAP_RECOVERY_REASON',
        ):
            invalid = subprocess.run(
                [sys.executable, str(AWS / 'validate-config.py')],
                env=dict(os.environ, **{**base, key: ''}),
                capture_output=True, text=True,
            )
            self.assertNotEqual(invalid.returncode, 0, key)

        both_enabled = {
            **base,
            'ADMIN_INITIAL_BOOTSTRAP_ENABLED': 'true',
            'ADMIN_BOOTSTRAP_EMAILS': 'first@example.invalid',
            'ADMIN_BOOTSTRAP_OPERATOR': 'bootstrap-operator',
            'ADMIN_BOOTSTRAP_APPROVER': 'bootstrap-approver',
            'ADMIN_BOOTSTRAP_IDENTITY_VERIFICATION_REFERENCE': 'IDV-BOOTSTRAP-001',
            'ADMIN_BOOTSTRAP_APPROVAL_REFERENCE': 'CHG-BOOTSTRAP-001',
        }
        both_result = subprocess.run(
            [sys.executable, str(AWS / 'validate-config.py')],
            env=dict(os.environ, **both_enabled),
            capture_output=True, text=True,
        )
        self.assertNotEqual(both_result.returncode, 0)

    def test_production_configuration_rejects_missing_or_invalid_deposit_encryption_key(self):
        valid = {
            'DEPLOY_ENVIRONMENT': 'prod',
            'APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT': '10000.00',
            'APP_WALLET_WITHDRAWAL_MINIMUM_AMOUNT': '10.00',
            'APP_WALLET_WITHDRAWAL_MAXIMUM_AMOUNT': '5000.00',
            'MYSQL_SSL_MODE': 'VERIFY_IDENTITY',
            'MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL': 'false',
            'BINGO_DEPOSIT_BANK_ENCRYPTION_KEY': base64.b64encode(b'0123456789abcdef0123456789abcdef').decode(),
            'VITE_API_BASE_URL': 'https://api.bingo.bakaroo.com',
            'ADMIN_PUBLIC_URL': 'https://admin.bingo.bakaroo.com',
            'PUBLIC_SITE_URL': 'https://bingo.bakaroo.com',
            'PUBLIC_SITE_INDEXABLE': 'true',
            'CORS_ALLOWED_ORIGINS': 'https://admin.bingo.bakaroo.com,https://bingo.bakaroo.com',
            'WEBSOCKET_ALLOWED_ORIGINS': 'https://admin.bingo.bakaroo.com,https://bingo.bakaroo.com',
            'ADMIN_ACCOUNT_ACTIVATION_URL': 'https://admin.bingo.bakaroo.com/activate-account',
            'APP_EMAIL_PROVIDER': 'smtp',
            'SPRING_MAIL_USERNAME': 'admin@example.invalid',
            'ADMIN_BOOTSTRAP_EMAILS': 'test-admin@example.invalid',
        }
        for override in [
            {'BINGO_DEPOSIT_BANK_ENCRYPTION_KEY': ''},
            {'BINGO_DEPOSIT_BANK_ENCRYPTION_KEY': 'not-base64'},
            {'BINGO_DEPOSIT_BANK_ENCRYPTION_KEY': base64.b64encode(b'too-short').decode()},
        ]:
            with self.subTest(override=override):
                result = subprocess.run([sys.executable, str(AWS / 'validate-config.py')],
                env={**os.environ, **valid, **override}, capture_output=True, text=True)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn('BINGO_DEPOSIT_BANK_ENCRYPTION_KEY must be Base64 encoding of exactly 32 bytes', result.stderr)
        production_yaml = (ROOT / 'bingo-backend/src/main/resources/application-prod.yml').read_text()
        self.assertIn('bank-account-encryption-key: ${BINGO_DEPOSIT_BANK_ENCRYPTION_KEY}', production_yaml)
        self.assertNotIn('bank-account-encryption-key: ${BINGO_DEPOSIT_BANK_ENCRYPTION_KEY:}', production_yaml)

    def test_develop_and_release_use_separate_deployment_environments(self):
        workflow = (ROOT / '.github/workflows/deploy.yml').read_text()
        self.assertIn('LIGHTSAIL_HOST', workflow)
        self.assertIn('LIGHTSAIL_USER', workflow)
        self.assertIn('LIGHTSAIL_SSH_KEY_B64', workflow)
        self.assertIn('ssh-keyscan -T 20 -H "$DEPLOY_HOST"', workflow)
        self.assertNotIn('LIGHTSAIL_KNOWN_HOSTS', workflow)
        self.assertIn('secrets.BINGO_FLOAT_BANK_ENCRYPTION_KEY', workflow)
        self.assertIn('vars.APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT', workflow)
        self.assertIn("branches:\n      - release", workflow)
        self.assertIn("github.event_name == 'workflow_dispatch'", workflow)
        self.assertIn("environment: ${{ github.ref == 'refs/heads/release' && 'prod' || 'test' }}", workflow)
        self.assertIn("DEPLOY_ENVIRONMENT: ${{ github.ref == 'refs/heads/release' && 'prod' || 'qa' }}", workflow)
        self.assertIn("github.ref == 'refs/heads/release' && 'bingo' || 'bingotest'", workflow)
        self.assertIn("github.ref == 'refs/heads/release' && '8081' || '8091'", workflow)
        self.assertIn('MYSQL_SSL_MODE: VERIFY_IDENTITY', workflow)
        self.assertIn("MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL: 'false'", workflow)
        self.assertIn('bingo-deploy-shared-host', workflow)
        self.assertNotIn('pull_request:', workflow)
        self.assertNotIn('APP_GAME_PAYOUTS_ENABLED', workflow)
        self.assertNotIn('Require payouts enabled before production promotion', workflow)
        self.assertNotIn("refs/heads/main", workflow)
        backend_deployment = (AWS / 'deploy-backend.sh').read_text()
        self.assertIn('qa) expected_database=bingotest; expected_port=8091;', backend_deployment)
        self.assertIn('prod) expected_database=bingo; expected_port=8081;', backend_deployment)
        self.assertIn(
            "'APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT':os.environ.get('APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT') or '10000.00'",
            backend_deployment,
        )
        self.assertNotIn('approve_initial_admin_bootstrap', workflow)
        self.assertNotIn('ADMIN_EMAIL_BOOTSTRAP_ENABLED', workflow)
        self.assertIn('ADMIN_INITIAL_BOOTSTRAP_ENABLED', workflow)
        self.assertIn('ADMIN_BOOTSTRAP_APPROVAL_REFERENCE', workflow)
        self.assertIn('ADMIN_BOOTSTRAP_RECOVERY_ENABLED', workflow)
        self.assertIn('ADMIN_BOOTSTRAP_EMAILS', workflow)
        self.assertNotIn('ADMIN_BOOTSTRAP_PASSWORD', workflow)
        self.assertNotIn('ADMIN_BOOTSTRAP_PHONE', workflow)
        self.assertNotIn('ADMIN_BOOTSTRAP_NAME', workflow)
        self.assertNotIn('ADMIN_BOOTSTRAP_EMAIL:', workflow)
        self.assertNotIn('apps@bakaroo.com,equarhishe@gmail.com', workflow)
        for relative in ('deployment/aws/deploy-backend.sh', 'deployment/aws/deploy-frontend.sh',
                         'deployment/admin/deploy-admin.sh', 'deployment/admin/rollback-admin.sh'):
            script = (ROOT / relative).read_text()
            self.assertIn('configure_pinned_ssh_host', script)
            for line in script.splitlines():
                if line.lstrip().startswith(('ssh ', 'scp ')):
                    self.assertIn('${SSH_OPTIONS[@]}', line, relative + ': ' + line)
        self.assertIn("'ADMIN_BOOTSTRAP_EMAILS':''", backend_deployment)
        self.assertIn("'ADMIN_INITIAL_BOOTSTRAP_ENABLED': 'false'", backend_deployment)
        self.assertIn("settings['DEPLOY_ENVIRONMENT']=os.environ['DEPLOY_ENVIRONMENT']", (ROOT / 'deployment/aws/deploy-backend.sh').read_text())
        deployment_checklist = (ROOT / 'deployment-steps.txt').read_text()
        self.assertIn('leave `ADMIN_BOOTSTRAP_EMAILS` empty in both Environments', deployment_checklist)
        self.assertNotIn('bootstrap runs automatically on backend deployments', deployment_checklist)

    def test_local_launcher_reads_database_credentials_from_config(self):
        launcher = (ROOT / 'deployment/deploy-local.sh').read_text()
        self.assertIn('--spring.config.import=file:.env[.properties]', launcher)
        self.assertIn('localhost:3307/bingotest', launcher)
        self.assertNotIn('--spring.datasource.username=', launcher)
        self.assertNotIn('--spring.datasource.password=', launcher)


class PinnedSshHostKeyTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory()
        cls.private_key = Path(cls.temp.name) / 'host'
        subprocess.run(['ssh-keygen', '-q', '-t', 'ed25519', '-N', '', '-f', str(cls.private_key)], check=True)
        cls.public_key = Path(str(cls.private_key) + '.pub').read_text().strip()

    @classmethod
    def tearDownClass(cls):
        cls.temp.cleanup()

    def test_missing_or_invalid_pin_fails_before_ssh(self):
        helper = ROOT / 'deployment/lib/pinned-ssh-host.sh'
        known_hosts = Path(self.temp.name) / 'known_hosts-missing'
        command = [BASH, '-c', 'source "$1"; configure_pinned_ssh_host "$2" "$3"',
                   'pinned-test', str(helper), 'deploy@example.invalid', str(known_hosts)]
        missing = subprocess.run(command, capture_output=True, text=True)
        self.assertNotEqual(missing.returncode, 0)
        invalid = subprocess.run(command, env=dict(os.environ, DEPLOY_SSH_HOST_KEY='ssh-ed25519 INVALID'),
                                 capture_output=True, text=True)
        self.assertNotEqual(invalid.returncode, 0)
        self.assertFalse(known_hosts.exists())

    def test_known_hosts_contains_the_supplied_pin_without_network_lookup(self):
        helper = ROOT / 'deployment/lib/pinned-ssh-host.sh'
        known_hosts = Path(self.temp.name) / 'known_hosts-pinned'
        result = subprocess.run(
            [BASH, '-c', 'source "$1"; configure_pinned_ssh_host "$2" "$3"; printf "%s\\n" "${SSH_OPTIONS[@]}"', 'pinned-test',
             str(helper), 'deploy@example.invalid', str(known_hosts)],
            env=dict(os.environ, DEPLOY_SSH_HOST_KEY=self.public_key), capture_output=True, text=True)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('StrictHostKeyChecking=yes', result.stdout)
        self.assertIn('GlobalKnownHostsFile=/dev/null', result.stdout)
        expected_pin = ' '.join(self.public_key.split()[:2])
        self.assertIn('example.invalid ' + expected_pin, known_hosts.read_text())

    def test_existing_known_hosts_file_is_used_without_extra_github_setting(self):
        helper = ROOT / 'deployment/lib/pinned-ssh-host.sh'
        known_hosts = Path(self.temp.name) / 'known_hosts-scanned'
        known_hosts.write_text('example.invalid ' + self.public_key + '\n')
        subprocess.run(['ssh-keygen', '-H', '-f', str(known_hosts)], check=True,
                       capture_output=True, text=True)
        result = subprocess.run(
            [BASH, '-c', 'source "$1"; configure_pinned_ssh_host "$2" "$3"; printf "%s\\n" "${SSH_OPTIONS[@]}"',
             'pinned-test', str(helper), 'deploy@example.invalid', str(known_hosts)],
            capture_output=True, text=True,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('StrictHostKeyChecking=yes', result.stdout)
        self.assertIn('GlobalKnownHostsFile=/dev/null', result.stdout)

    @unittest.skipIf(os.name == 'nt', 'Shell expects a POSIX python3 command')
    def test_mobile_release_url_requires_https(self):
        validator = ROOT / 'bingo-player/tooling/validate_release_api_base_url.sh'
        accepted = subprocess.run(
            [BASH, str(validator), 'https://api.test.bingo.bakaroo.com'],
            capture_output=True, text=True,
        )
        self.assertEqual(accepted.returncode, 0, accepted.stderr)

        blocked_http = subprocess.run(
            [BASH, str(validator), 'http://api.test.bingo.bakaroo.com'],
            capture_output=True, text=True,
        )
        self.assertNotEqual(blocked_http.returncode, 0)
        self.assertIn('must use HTTPS', blocked_http.stderr)

        rejected = subprocess.run(
            [BASH, str(validator), 'https://api.example.invalid', '--allow-test-http'],
            capture_output=True, text=True,
        )
        self.assertNotEqual(rejected.returncode, 0)
        self.assertIn('Usage:', rejected.stderr)

class BackendFlywayPreflightTest(unittest.TestCase):
    def test_masked_backend_unit_is_unmasked_before_health_check_and_replacement(self):
        source = BACKEND_DEPLOY.read_text()
        mask_check = source.index('unit_load_state="$(systemctl show "$service_name" --property=LoadState --value)"')
        unmask = source.index('systemctl unmask "$service_name"')
        runtime_unmask = source.index('systemctl --runtime unmask "$service_name"', unmask)
        reload_units = source.index('systemctl daemon-reload', runtime_unmask)
        refreshed_mask_check = source.index(
            'unit_load_state="$(systemctl show "$service_name" --property=LoadState --value)"',
            mask_check + 1,
        )
        health_check = source.index('previous_backend_healthy=false', reload_units)
        replace_artifact = source.index(
            'install -o bingo -g bingo -m 644 "$incoming/backend.jar"', health_check,
        )
        self.assertLess(mask_check, unmask)
        self.assertLess(unmask, runtime_unmask)
        self.assertLess(runtime_unmask, reload_units)
        self.assertLess(reload_units, refreshed_mask_check)
        self.assertLess(refreshed_mask_check, health_check)
        self.assertLess(reload_units, health_check)
        self.assertLess(health_check, replace_artifact)
        self.assertIn('if [[ "$unit_load_state" == masked ]]; then', source)

    def test_test_and_production_deployments_use_isolated_schema_and_ports(self):
        source = BACKEND_DEPLOY.read_text()
        self.assertIn(
            'qa) expected_database=bingotest; expected_port=8091; expected_ssl_mode=VERIFY_IDENTITY; allow_public_key_retrieval=false ;;',
            source,
        )
        self.assertIn(
            'prod) expected_database=bingo; expected_port=8081; expected_ssl_mode=VERIFY_IDENTITY; allow_public_key_retrieval=false ;;',
            source,
        )
        production_config = (ROOT / 'bingo-backend/src/main/resources/application-prod.yml').read_text()
        self.assertIn('MYSQL_SSL_MODE:VERIFY_IDENTITY', production_config)
        self.assertIn('MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL:false', production_config)
        self.assertIn('environment: ${BINGO_DEPLOYMENT_ENVIRONMENT:prod}', production_config)
        self.assertIn('http://127.0.0.1:$server_port/actuator/health', source)
        self.assertNotIn('http://127.0.0.1:8081/actuator/health', source)

        service = (AWS / 'bingo-backend.service').read_text()
        self.assertNotIn('Environment=SERVER_PORT=8081', service)
        self.assertNotIn('-Xmx1g', service)
        self.assertIn('EnvironmentFile=/opt/bingo/.env', service)
        self.assertIn('ReadWritePaths=/opt/bingo/logs /opt/bingo-apk', service)
        deployment = BACKEND_DEPLOY.read_text()
        self.assertIn('/opt/bingotest', deployment)
        self.assertIn('service_name=bingo-backend-test', deployment)
        self.assertIn("defaults['BINGO_DEPLOYMENT_ENVIRONMENT']=deployment_label", deployment)
        self.assertIn("'BINGO_DEPLOYMENT_ENVIRONMENT': 'prod' if deployment_environment == 'prod' else 'qa'", deployment)
        self.assertIn("APP_PLAYER_APK_ENABLED':'true' if is_production else 'false'", deployment)
        self.assertIn("APP_PLAYER_APK_DOWNLOAD_URL':'https://bingo.bakaroo.com/download-apk' if is_production else ''", deployment)

        nginx = (AWS / 'nginx-bingo.conf.template').read_text()
        self.assertEqual(nginx.count('http://127.0.0.1:${API_PORT}'), 5)
        test_nginx = (AWS / 'nginx-bingo-test.conf.template').read_text()
        self.assertEqual(test_nginx.count('http://127.0.0.1:${API_PORT}'), 3)
        self.assertIn('/var/www/bingotest/admin', test_nginx)
        self.assertIn('/var/www/bingotest/website', test_nginx)
        for test_domain in ('test.bingo.bakaroo.com', 'admin.test.bingo.bakaroo.com', 'api.test.bingo.bakaroo.com'):
            self.assertIn(f'server_name {test_domain};', test_nginx)
        self.assertIn('listen 443 ssl http2;', test_nginx)
        self.assertIn('/etc/letsencrypt/live/bingo-test-platform/fullchain.pem', test_nginx)
        self.assertIn('return 301 https://$host$request_uri;', test_nginx)
        self.assertIn('wss://api.test.bingo.bakaroo.com', test_nginx)
        self.assertIn('/var/www/bingo/admin', nginx)
        self.assertIn('/var/www/bingo/website', nginx)
        self.assertIn('location = /download-apk {', nginx)
        self.assertIn('proxy_pass http://127.0.0.1:${API_PORT}/download-apk;', nginx)
        self.assertNotIn('alias /opt/bingo-apk/bingo-player-android.apk;', nginx)
        self.assertIn('location = /api/v1/admin/player-app/apk {', nginx)
        self.assertIn('client_max_body_size 110m;', nginx)
        self.assertNotIn('location = /download-apk.sha256 {', nginx)
        production_setup = (AWS / 'setup-web-host.sh').read_text()
        for production_domain in ('bingo.bakaroo.com', 'admin.bingo.bakaroo.com', 'api.bingo.bakaroo.com'):
            self.assertIn(production_domain, production_setup)
        self.assertIn('API_PORT="${API_PORT:-8081}"', production_setup)
        test_setup = (AWS / 'setup-test-web-host.sh').read_text()
        self.assertIn('API_PORT=8091', test_setup)
        self.assertIn('bingo-test.conf', test_setup)
        self.assertIn('certbot certonly', test_setup)
        self.assertIn('--cert-name "$CERT_NAME"', test_setup)
        self.assertIn('https://$domain/healthz', test_setup)
        self.assertIn('bingo.conf', production_setup)
        frontend_deployment = (AWS / 'deploy-frontend.sh').read_text()
        self.assertIn('site_root=/var/www/bingotest', frontend_deployment)
        self.assertIn('site_root=/var/www/bingo', frontend_deployment)
        self.assertIn('mv -Tf "$temporary_link" "$legacy_target"', frontend_deployment)
        self.assertIn("required=['MYSQL_HOST','MYSQL_USER','MYSQL_PASSWORD'", deployment)
        self.assertIn("MYSQL_SSL_MODE", deployment)
        self.assertIn('work_root="${RUNNER_TEMP:-${TMPDIR:-/tmp}}"', deployment)
        self.assertIn('work="$(mktemp -d "$work_root/bingo-backend.XXXXXXXX")"', deployment)

    def test_backend_remote_staging_uses_private_opt_directory_and_is_cleaned(self):
        deployment = BACKEND_DEPLOY.read_text()
        self.assertIn('staging_directory=/opt/bingo-deploy', deployment)
        self.assertIn(
            'sudo -n install -d -o "$(id -un)" -g "$(id -gn)" -m 700 "$staging_directory"',
            deployment,
        )
        self.assertIn('mktemp -d "$staging_directory/backend.XXXXXXXX"', deployment)
        self.assertIn('^/opt/bingo-deploy/backend\\.[a-zA-Z0-9]+$', deployment)
        self.assertIn('ssh "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$SERVER" "rm -rf \'$remote\'"', deployment)

    def test_empty_failed_migration_list_is_null_safe(self):
        source = BACKEND_DEPLOY.read_text()
        self.assertIn(
            "SELECT COALESCE(GROUP_CONCAT(version ORDER BY installed_rank SEPARATOR ', '), '')",
            source,
        )

    def test_v41_repair_stops_then_rechecks_before_deleting(self):
        source = BACKEND_DEPLOY.read_text()
        repair = source.split('repair_failed_removed_v41_migration() {', 1)[1].split(
            '\n}\n\nschema_version_before_deploy=', 1
        )[0]
        validation = repair.index("if failed_rows != [['41', removed_migration]]:")
        stop = repair.index("subprocess.run(['systemctl', 'stop', service_name], check=True)")
        recheck = repair.index("failed = subprocess.run(base + ['--execute', failed_query]", stop)
        deletion = repair.index("DELETE FROM flyway_schema_history", recheck)
        self.assertLess(validation, stop)
        self.assertLess(stop, recheck)
        self.assertLess(recheck, deletion)
        self.assertEqual(repair.count("failed = subprocess.run(base + ['--execute', failed_query]"), 2)


class TestDatabaseIsolationTest(unittest.TestCase):
    def test_test_schema_connection_uses_identity_verified_tls(self):
        defaults = test_database.mysql_defaults({
            'MYSQL_HOST': 'database.example.invalid',
            'MYSQL_DATABASE': 'bingotest',
            'MYSQL_USER': 'bingo_test',
            'MYSQL_PASSWORD': "secret'\\value",
            'MYSQL_SSL_MODE': 'VERIFY_IDENTITY',
            'MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL': 'false',
        })
        self.assertIn('host="database.example.invalid"', defaults)
        self.assertIn('database=bingotest', defaults)
        self.assertIn('ssl-mode=VERIFY_IDENTITY', defaults)
        self.assertIn('ssl-ca=/etc/bingo/database-ca-bundle.pem', defaults)
        self.assertNotIn('create database', defaults.lower())

    def test_rejects_wrong_schema_tls_settings_and_invalid_credentials(self):
        settings = {
            'MYSQL_HOST': 'database.example.invalid',
            'MYSQL_DATABASE': 'bingotest',
            'MYSQL_USER': 'bingo_test',
            'MYSQL_PASSWORD': 'secret',
            'MYSQL_SSL_MODE': 'VERIFY_IDENTITY',
            'MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL': 'false',
        }
        invalid_settings = [
            {**settings, 'MYSQL_DATABASE': 'bingo'},
            {**settings, 'MYSQL_SSL_MODE': 'DISABLED'},
            {**settings, 'MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL': 'true'},
            {**settings, 'MYSQL_PASSWORD': 'bad\npassword'},
        ]
        for invalid in invalid_settings:
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                test_database.mysql_defaults(invalid)


class BackendUnitRenderingTest(unittest.TestCase):
    def test_rendering_preserves_template_and_produces_nonempty_unit_for_each_environment(self):
        source = BACKEND_DEPLOY.read_text()
        start = source.index('sed "s|/opt/bingo|$app_root|g; s|bingo-backend|$service_name|g"')
        end = source.index('systemctl daemon-reload', start)
        render_and_install = source[start:end]
        rendering = render_and_install[:render_and_install.index('install -o')]
        template = (AWS / 'bingo-backend.service').read_text()
        for app_root, service_name, apk_root in [
                ('/opt/bingo', 'bingo-backend', '/opt/bingo-apk'),
                ('/opt/bingotest', 'bingo-backend-test', '/opt/bingotest-apk')]:
            with self.subTest(service_name=service_name), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                (root / 'bingo-backend.service').write_text(template)
                unit = root / 'installed.service'
                subprocess.run([BASH, '-e', '-c', rendering], check=True,
                               env={**os.environ, 'incoming': directory, 'app_root': app_root,
                                    'service_name': service_name})
                unit = root / f'{service_name}.rendered.service'
                self.assertEqual((root / 'bingo-backend.service').read_text(), template)
                rendered = unit.read_text()
                self.assertIn('[Service]', rendered)
                self.assertIn(f'WorkingDirectory={app_root}', rendered)
                self.assertIn(f'ReadWritePaths={app_root}/logs {apk_root}', rendered)


if __name__ == '__main__':
    unittest.main()
