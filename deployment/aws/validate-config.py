"""Validate public deployment settings before building or connecting to a host."""
import os
import base64
from decimal import Decimal, InvalidOperation
from urllib.parse import urlsplit
origins = {}
deployment_environment = os.environ.get('DEPLOY_ENVIRONMENT', 'prod')
if deployment_environment not in ('test', 'prod'):
    raise SystemExit('DEPLOY_ENVIRONMENT must be test or prod')
if deployment_environment == 'prod':
    try:
        deposit_maximum = Decimal(os.environ['APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT'])
        if (deposit_maximum <= 0 or deposit_maximum > Decimal('99999999999999999.99')
                or deposit_maximum.as_tuple().exponent < -2):
            raise ValueError()
    except (KeyError, InvalidOperation, ValueError):
        raise SystemExit('Production deployment requires a valid APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT '
                         '(positive ETB amount, at most 2 decimals)')
    try:
        withdrawal_minimum = Decimal(os.environ['APP_WALLET_WITHDRAWAL_MINIMUM_AMOUNT'])
        withdrawal_maximum = Decimal(os.environ['APP_WALLET_WITHDRAWAL_MAXIMUM_AMOUNT'])
        if (withdrawal_minimum <= 0 or withdrawal_maximum < withdrawal_minimum
                or withdrawal_minimum.as_tuple().exponent < -2
                or withdrawal_maximum.as_tuple().exponent < -2):
            raise ValueError()
    except (KeyError, InvalidOperation, ValueError):
        raise SystemExit('Production deployment requires valid APP_WALLET_WITHDRAWAL_MINIMUM_AMOUNT and '
                         'APP_WALLET_WITHDRAWAL_MAXIMUM_AMOUNT policy values (positive ETB amounts, at most 2 decimals, max >= min)')
expected_ssl = 'VERIFY_IDENTITY'
expected_public_key_retrieval = 'false'
if os.environ.get('MYSQL_SSL_MODE', '').strip() != expected_ssl:
    raise SystemExit('MYSQL_SSL_MODE must be explicitly set to ' + expected_ssl + ' for ' + deployment_environment)
if os.environ.get('MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL', '').strip().lower() != expected_public_key_retrieval:
    raise SystemExit('MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL must be explicitly set to ' + expected_public_key_retrieval + ' for ' + deployment_environment)
allowed_schemes = {'https'}
for key in ('VITE_API_BASE_URL', 'ADMIN_PUBLIC_URL', 'PUBLIC_SITE_URL'):
    value = os.environ.get(key, '')
    url = urlsplit(value)
    if (url.scheme not in allowed_schemes or not url.hostname or url.username or url.password
            or url.path or url.query or url.fragment
            or url.hostname in ('localhost', '127.0.0.1', '::1')):
        raise SystemExit(key + ' must be a public HTTPS origin without a trailing slash or path')
    origins[key] = value
expected_hosts = (
    {'api.test.bingo.bakaroo.com', 'admin.test.bingo.bakaroo.com', 'test.bingo.bakaroo.com'}
    if deployment_environment == 'test'
    else {'api.bingo.bakaroo.com', 'admin.bingo.bakaroo.com', 'bingo.bakaroo.com'}
)
if {urlsplit(value).hostname for value in origins.values()} != expected_hosts:
    raise SystemExit('Configured API, Admin, and website hosts do not match DEPLOY_ENVIRONMENT')
if os.environ.get('PUBLIC_SITE_INDEXABLE') not in ('true', 'false'):
    raise SystemExit('PUBLIC_SITE_INDEXABLE must be true or false')
for key in ('CORS_ALLOWED_ORIGINS', 'WEBSOCKET_ALLOWED_ORIGINS'):
    allowed = {origin.strip().rstrip('/') for origin in os.environ.get(key, '').split(',')}
    if not {origins['ADMIN_PUBLIC_URL'], origins['PUBLIC_SITE_URL']}.issubset(allowed):
        raise SystemExit(key + ' must include ADMIN_PUBLIC_URL and PUBLIC_SITE_URL')
activation = urlsplit(os.environ.get('ADMIN_ACCOUNT_ACTIVATION_URL', ''))
admin_url = urlsplit(origins['ADMIN_PUBLIC_URL'])
if (activation.scheme != admin_url.scheme or activation.netloc != admin_url.netloc
        or not activation.path or activation.username or activation.password):
    raise SystemExit('ADMIN_ACCOUNT_ACTIVATION_URL must use the admin origin and activation route')
import re
initial_bootstrap_enabled = os.environ.get('ADMIN_INITIAL_BOOTSTRAP_ENABLED', 'false').strip().lower()
recovery_enabled = os.environ.get('ADMIN_BOOTSTRAP_RECOVERY_ENABLED', 'false').strip().lower()
if initial_bootstrap_enabled not in ('true', 'false'):
    raise SystemExit('ADMIN_INITIAL_BOOTSTRAP_ENABLED must be true or false')
if recovery_enabled not in ('true', 'false'):
    raise SystemExit('ADMIN_BOOTSTRAP_RECOVERY_ENABLED must be true or false')
if deployment_environment not in ('test', 'prod'):
    if initial_bootstrap_enabled == 'true' or recovery_enabled == 'true':
        raise SystemExit(
            'Production administrator bootstrap and recovery controls are disabled outside DEPLOY_ENVIRONMENT=prod'
        )
if deployment_environment == 'test' and os.environ.get('ADMIN_BOOTSTRAP_EMAILS', '').strip() \
        and initial_bootstrap_enabled != 'true':
    raise SystemExit('Test ADMIN_BOOTSTRAP_EMAILS requires ADMIN_INITIAL_BOOTSTRAP_ENABLED=true')
if initial_bootstrap_enabled == 'true' and recovery_enabled == 'true':
    raise SystemExit('Initial administrator bootstrap and invitation recovery cannot run together')


def require_independent_authorization(operator_key, approver_key, identity_key, approval_key, prefix):
    operator = os.environ.get(operator_key, '').strip()
    approver = os.environ.get(approver_key, '').strip()
    identity_reference = os.environ.get(identity_key, '').strip()
    approval_reference = os.environ.get(approval_key, '').strip()
    if (not operator or len(operator) > 120 or not approver or len(approver) > 120
            or operator.casefold() == approver.casefold()):
        raise SystemExit(prefix + ' requires distinct non-empty operator and approver identities')
    if (not identity_reference or len(identity_reference) > 128
            or not approval_reference or len(approval_reference) > 128):
        raise SystemExit(prefix + ' requires identity-verification and approval references')


if initial_bootstrap_enabled == 'true':
    emails = [email.strip() for email in os.environ.get('ADMIN_BOOTSTRAP_EMAILS', '').split(',')]
    if (len(emails) < 1 or len(emails) > 2
            or any(len(email) > 255 or not re.fullmatch(r'[^\s@]+@[^\s@]+\.[^\s@]+', email)
                   for email in emails)
            or len({email.casefold() for email in emails}) != len(emails)):
        raise SystemExit('Initial bootstrap requires one or two distinct valid ADMIN_BOOTSTRAP_EMAILS addresses')
    require_independent_authorization(
        'ADMIN_BOOTSTRAP_OPERATOR',
        'ADMIN_BOOTSTRAP_APPROVER',
        'ADMIN_BOOTSTRAP_IDENTITY_VERIFICATION_REFERENCE',
        'ADMIN_BOOTSTRAP_APPROVAL_REFERENCE',
        'Initial bootstrap',
    )
if recovery_enabled == 'true':
    require_independent_authorization(
        'ADMIN_BOOTSTRAP_RECOVERY_OPERATOR',
        'ADMIN_BOOTSTRAP_RECOVERY_APPROVER',
        'ADMIN_BOOTSTRAP_RECOVERY_IDENTITY_VERIFICATION_REFERENCE',
        'ADMIN_BOOTSTRAP_RECOVERY_APPROVAL_REFERENCE',
        'Bootstrap invitation recovery',
    )
    recovery_reason = os.environ.get('ADMIN_BOOTSTRAP_RECOVERY_REASON', '').strip()
    if not recovery_reason or len(recovery_reason) > 500:
        raise SystemExit('Bootstrap invitation recovery requires an incident reason of at most 500 characters')


provider = os.environ.get('APP_EMAIL_PROVIDER', '').strip()
if provider not in ('smtp', 'graph'):
    raise SystemExit('APP_EMAIL_PROVIDER must be explicitly set to smtp or graph')
if provider == 'graph':
    for key in ('TENANT_ID', 'CLIENT_ID', 'CLIENT_SECRET'):
        if not os.environ.get('MICROSOFT_GRAPH_' + key):
            raise SystemExit('MICROSOFT_GRAPH_' + key + ' is required for Graph email')
    import re
    if not re.fullmatch(r'[^\s@]+@[^\s@]+\.[^\s@]+', os.environ.get('APP_EMAIL_FROM', '')):
        raise SystemExit('APP_EMAIL_FROM must be the Graph sender mailbox email address')
elif not os.environ.get('SPRING_MAIL_USERNAME', '').strip():
    raise SystemExit('SPRING_MAIL_USERNAME is required for SMTP email')

key = os.environ.get('BINGO_DEPOSIT_BANK_ENCRYPTION_KEY', '').strip()
try:
    if len(base64.b64decode(key, validate=True)) != 32:
        raise ValueError()
except Exception:
    raise SystemExit('BINGO_DEPOSIT_BANK_ENCRYPTION_KEY must be Base64 encoding of exactly 32 bytes')
print('Bingo deployment URLs, origins, Admin bootstrap recipients, and email provider configuration validated')
