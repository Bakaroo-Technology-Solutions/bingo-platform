#!/usr/bin/env python3
"""Create the production Bingo database and grant the production app account access."""

import argparse
import os
from pathlib import Path
import re
import shlex
import subprocess
from urllib.parse import urlsplit


ROOT = Path(__file__).resolve().parents[2]
DEFAULT_RESOURCES = ROOT / "deployment" / "resources.txt"
DEFAULT_SSH_KEY = Path.home() / ".ssh" / "LightsailDefaultKey-us-east-2.pem"
DATABASE = "bingo"
RDS_CA_BUNDLE = "/etc/bingo/database-ca-bundle.pem"
EXISTS_SQL = "SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name='bingo';"
REMOTE_TEMPLATE = """set -eu
umask 077
work_dir=$(mktemp -d "${{HOME:?}}/.bingo-db-provision.XXXXXX")
trap 'rm -rf -- "$work_dir"' EXIT
config_file="$work_dir/client.cnf"
cat > "$config_file"
chmod 600 "$config_file"
mysql --defaults-file="$config_file" --no-login-paths --connect-timeout=15 \\
  --batch --skip-column-names {database} --execute {sql}
"""

_MYSQL_USER = re.compile(r"[A-Za-z0-9_.-]{1,32}")
_MYSQL_ACCOUNT_HOST = re.compile(r"[A-Za-z0-9_.:%-]{1,255}")
_SSH_USER = re.compile(r"[A-Za-z_][A-Za-z0-9_-]*")


def load_resources(path: Path) -> dict[str, str]:
    settings = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.lstrip().startswith("#") or ":" not in line:
            continue
        key, value = line.split(":", 1)
        settings[key.strip().casefold()] = value.strip()
    required = (
        "ec2",
        "ssh key user name",
        "db url",
        "db port",
        "db username",
        "db password",
        "db bootstrap username",
        "db bootstrap password",
        "db app account host",
        "production db host",
        "production db port",
        "production db app username",
        "production db app account host",
    )
    missing = [key for key in required if not settings.get(key)]
    if missing:
        raise ValueError("Missing required resource fields: " + ", ".join(missing))
    return settings


def _database_target(settings: dict[str, str]) -> tuple[str, int | None, str | None]:
    raw_url = settings["db url"].strip()
    if raw_url.startswith("jdbc:"):
        raw_url = raw_url[len("jdbc:"):]
    parsed = urlsplit(raw_url if "://" in raw_url else "//" + raw_url)
    if parsed.scheme not in ("", "mysql") or not parsed.hostname or parsed.username or parsed.password:
        raise ValueError("db url must identify a MySQL host and contain no embedded credentials")
    try:
        url_port = parsed.port
    except ValueError as error:
        raise ValueError("db url must contain a valid TCP port") from error
    path = parsed.path
    if path not in ("", "/", "/bingo"):
        raise ValueError("db url may omit its schema or name only the production bingo schema")
    schema = DATABASE if path == "/bingo" else None
    return parsed.hostname, url_port, schema


def database_host(settings: dict[str, str]) -> str:
    return _database_target(settings)[0]


def _valid_port(value: str, name: str) -> int:
    if not value.isdecimal() or not 1 <= int(value) <= 65535:
        raise ValueError(f"{name} must be a valid TCP port")
    return int(value)


def _valid_account(settings: dict[str, str]) -> tuple[str, str]:
    app_username = settings["db username"]
    app_host = settings["db app account host"]
    if not _MYSQL_USER.fullmatch(app_username):
        raise ValueError("db username is invalid for a safely quoted MySQL account")
    if not _MYSQL_ACCOUNT_HOST.fullmatch(app_host):
        raise ValueError("db app account host is invalid for a safely quoted MySQL account")
    if app_username != settings["production db app username"]:
        raise ValueError("db username does not match the trusted production app account")
    if app_host != settings["production db app account host"]:
        raise ValueError("db app account host does not match the trusted production app account")
    bootstrap_username = settings["db bootstrap username"]
    if not _MYSQL_USER.fullmatch(bootstrap_username):
        raise ValueError("db bootstrap username is invalid")
    if bootstrap_username == app_username:
        raise ValueError("bootstrap credentials must use a separate MySQL account from the app")
    return app_username, app_host


def validate_production_target(settings: dict[str, str]) -> None:
    host, url_port, _ = _database_target(settings)
    configured_port = _valid_port(settings["db port"], "db port")
    expected_host = settings["production db host"].strip().casefold()
    expected_port = _valid_port(settings["production db port"], "production db port")
    if not expected_host:
        raise ValueError("production db host must be configured")
    if host.casefold() != expected_host:
        raise ValueError("db url host does not match the trusted production database host")
    if configured_port != expected_port or (url_port is not None and url_port != expected_port):
        raise ValueError("database port does not match the trusted production database port")
    _valid_account(settings)


def ssh_target(settings: dict[str, str]) -> str:
    raw_host = settings["ec2"].strip()
    configured_user = settings["ssh key user name"].strip()
    if "@" in raw_host:
        if raw_host.count("@") != 1:
            raise ValueError("EC2 SSH destination must contain one username and one host")
        user, host = raw_host.split("@", 1)
        if user != configured_user:
            raise ValueError("EC2 SSH username does not match ssh key user name")
    else:
        user, host = configured_user, raw_host
    if not _SSH_USER.fullmatch(user):
        raise ValueError("SSH username is invalid")
    labels = host.split(".")
    if not host or any(
        not re.fullmatch(r"[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?", label)
        for label in labels
    ):
        raise ValueError("EC2 host is invalid")
    return f"{user}@{host}"


def mysql_defaults(settings: dict[str, str], *, account: str = "app") -> str:
    port = _valid_port(settings["db port"], "db port")
    host = database_host(settings)
    if account == "app":
        username, password = settings["db username"], settings["db password"]
    elif account == "bootstrap":
        username, password = settings["db bootstrap username"], settings["db bootstrap password"]
    else:
        raise ValueError("Unknown MySQL credential account")
    if any(character in value for value in (host, username, password) for character in ("\0", "\n", "\r")):
        raise ValueError("Database connection settings must be single-line values")

    def option(value: str) -> str:
        return '"' + value.replace("\\", "\\\\").replace('"', '\\"') + '"'

    return "\n".join(
        [
            "[client]",
            "protocol=tcp",
            f"host={option(host)}",
            f"port={port}",
            f"user={option(username)}",
            f"password={option(password)}",
            "ssl-mode=VERIFY_IDENTITY",
            f"ssl-ca={RDS_CA_BUNDLE}",
            "",
        ]
    )


def _mysql_grantee(app_username: str, app_host: str) -> str:
    return f"'{app_username}'@'{app_host}'"


def provisioning_sql(app_username: str, app_host: str) -> str:
    grantee = _mysql_grantee(app_username, app_host)
    return (
        "CREATE DATABASE IF NOT EXISTS `bingo` "
        "CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci; "
        f"GRANT ALL PRIVILEGES ON `bingo`.* TO {grantee}; "
        "SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name='bingo'; "
        f"SHOW GRANTS FOR {grantee};"
    )


def readiness_sql(app_username: str, app_host: str) -> str:
    return EXISTS_SQL + f" SHOW GRANTS FOR {_mysql_grantee(app_username, app_host)};"


def has_required_grant(output: str, app_username: str, app_host: str) -> bool:
    targets = (
        re.escape(f"`{app_username}`@`{app_host}`"),
        re.escape(_mysql_grantee(app_username, app_host)),
    )
    target = "|".join(targets)
    return any(
        "ALL PRIVILEGES" in line.upper()
        and re.search(
            rf"\bON\s+`bingo`\.\*\s+TO\s+(?:{target})(?:\s|$)",
            line,
            re.IGNORECASE,
        )
        for line in output.splitlines()
    )


def run_mysql(
    settings: dict[str, str],
    key_path: Path,
    known_hosts: Path,
    sql: str,
    *,
    account: str,
    database: str | None = None,
) -> str:
    if not key_path.is_file():
        raise ValueError("SSH private key was not found")
    if not known_hosts.is_file():
        raise ValueError("SSH known_hosts file was not found; pin the EC2 host before connecting")
    database_argument = f"--database={shlex.quote(database)}" if database else ""
    remote_command = REMOTE_TEMPLATE.format(
        sql=shlex.quote(sql),
        database=database_argument,
    )
    command = [
        "ssh",
        "-i",
        str(key_path),
        "-o",
        "BatchMode=yes",
        "-o",
        "StrictHostKeyChecking=yes",
        "-o",
        f"UserKnownHostsFile={known_hosts}",
        "-o",
        "GlobalKnownHostsFile=/dev/null",
        "-o",
        "ConnectTimeout=15",
        ssh_target(settings),
        remote_command,
    ]
    result = subprocess.run(
        command,
        input=mysql_defaults(settings, account=account),
        capture_output=True,
        text=True,
        timeout=60,
        check=False,
    )
    if result.returncode:
        error = result.stderr.strip() or "remote MySQL command failed"
        sensitive_values = (
            settings["db password"],
            settings["db bootstrap password"],
            settings["db username"],
            settings["db bootstrap username"],
            database_host(settings),
        )
        for sensitive in sensitive_values:
            if sensitive:
                error = error.replace(sensitive, "[REDACTED]")
        raise RuntimeError(f"Production database operation failed (exit {result.returncode}): {error}")
    return result.stdout.strip()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--resources", type=Path, default=DEFAULT_RESOURCES)
    parser.add_argument("--ssh-key", type=Path)
    parser.add_argument("--known-hosts", type=Path, default=Path.home() / ".ssh" / "known_hosts")
    parser.add_argument("--apply", action="store_true", help="create the database if absent and grant app access")
    parser.add_argument("--confirm-production", action="store_true")
    args = parser.parse_args()
    if args.apply != args.confirm_production:
        parser.error("--apply and --confirm-production must be supplied together")

    settings = load_resources(args.resources)
    validate_production_target(settings)
    app_username, app_host = _valid_account(settings)
    key_path = args.ssh_key or (Path(os.environ["SSH_KEY"]) if os.environ.get("SSH_KEY") else None)
    if key_path is None:
        configured_key = Path(settings.get("ssh key path", "")).expanduser()
        key_path = configured_key if configured_key.is_file() else DEFAULT_SSH_KEY

    if args.apply:
        result = run_mysql(
            settings,
            key_path,
            args.known_hosts,
            provisioning_sql(app_username, app_host),
            account="bootstrap",
        )
        lines = result.splitlines()
        if not lines or lines[0] != "1" or not has_required_grant(result, app_username, app_host):
            raise RuntimeError("Provisioning did not verify the bingo database and explicit app-account grant")
        try:
            app_result = run_mysql(
                settings,
                key_path,
                args.known_hosts,
                "SELECT 1;",
                account="app",
                database=DATABASE,
            )
        except RuntimeError as error:
            raise RuntimeError(
                "The production grant was created, but the app credentials failed the connectivity check"
            ) from error
        if app_result != "1":
            raise RuntimeError("The production app credentials did not pass the database connectivity check")
        print("Production database bingo exists, its explicit app grant is verified, and app credentials connect.")
    else:
        result = run_mysql(
            settings,
            key_path,
            args.known_hosts,
            readiness_sql(app_username, app_host),
            account="bootstrap",
        )
        lines = result.splitlines()
        if not lines or lines[0] not in ("0", "1"):
            raise RuntimeError("Could not verify the production database state")
        if lines[0] == "0":
            print("Production database bingo is absent or not visible to the bootstrap account; no changes were made.")
            print("To create it and grant app privileges, rerun with --apply --confirm-production.")
        elif has_required_grant(result, app_username, app_host):
            try:
                app_result = run_mysql(
                    settings,
                    key_path,
                    args.known_hosts,
                    "SELECT 1;",
                    account="app",
                    database=DATABASE,
                )
            except RuntimeError as error:
                raise RuntimeError(
                    "The production schema grant is present, but app credentials failed the connectivity check"
                ) from error
            if app_result != "1":
                raise RuntimeError("The production app credentials did not pass the database connectivity check")
            print("Production database bingo and its app grant are verified; app credentials connect.")
        else:
            print("Production database bingo exists, but the explicit app-account grant is missing.")
            print("To grant app privileges, rerun with --apply --confirm-production.")


if __name__ == "__main__":
    main()
