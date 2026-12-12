#!/usr/bin/env python3
"""Create the production Bingo database and grant the connected account access."""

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
PROVISION_SQL = (
    "CREATE DATABASE IF NOT EXISTS `bingo` "
    "CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci; "
    "GRANT ALL PRIVILEGES ON `bingo`.* TO CURRENT_USER; "
    "SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name='bingo'; "
    "SHOW GRANTS FOR CURRENT_USER;"
)
EXISTS_SQL = "SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name='bingo';"
READINESS_SQL = EXISTS_SQL + " SHOW GRANTS FOR CURRENT_USER;"
REMOTE_TEMPLATE = """set -eu
umask 077
config_file=$(mktemp "${{HOME:?}}/.bingo-db-provision.XXXXXX")
trap 'rm -f "$config_file"' EXIT
cat > "$config_file"
chmod 600 "$config_file"
mysql --defaults-extra-file="$config_file" --connect-timeout=15 \\
  --batch --skip-column-names --execute {sql}
"""


def load_resources(path: Path) -> dict[str, str]:
    settings = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.lstrip().startswith("#") or ":" not in line:
            continue
        key, value = line.split(":", 1)
        settings[key.strip().casefold()] = value.strip()
    required = ("ec2", "ssh key user name", "db url", "db port", "db username", "db password")
    missing = [key for key in required if not settings.get(key)]
    if missing:
        raise ValueError("Missing required resource fields: " + ", ".join(missing))
    return settings


def database_host(settings: dict[str, str]) -> str:
    raw_url = settings["db url"].strip()
    if raw_url.startswith("jdbc:"):
        raw_url = raw_url[len("jdbc:"):]
    parsed = urlsplit(raw_url if "://" in raw_url else "//" + raw_url)
    if parsed.scheme not in ("", "mysql") or not parsed.hostname or parsed.username or parsed.password:
        raise ValueError("db url must identify a MySQL host and contain no embedded credentials")
    return parsed.hostname


def ssh_target(settings: dict[str, str]) -> str:
    host = settings["ec2"].strip()
    user = settings["ssh key user name"].strip()
    if "@" in host:
        target = host
    else:
        if not re.fullmatch(r"[a-zA-Z_][a-zA-Z0-9_-]*", user):
            raise ValueError("ssh key user name is invalid")
        target = f"{user}@{host}"
    target_host = target.rsplit("@", 1)[-1]
    if not re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9.-]*", target_host):
        raise ValueError("EC2 host is invalid")
    return target


def mysql_defaults(settings: dict[str, str]) -> str:
    port = settings["db port"]
    if not port.isdecimal() or not 1 <= int(port) <= 65535:
        raise ValueError("db port must be a valid TCP port")
    username = settings["db username"]
    password = settings["db password"]
    host = database_host(settings)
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


def has_required_grant(output: str) -> bool:
    return any(
        "ALL PRIVILEGES" in line.upper()
        and re.search(r"\bON\s+`bingo`\.\*\s+TO\b", line, re.IGNORECASE)
        for line in output.splitlines()
    )


def run_mysql(settings: dict[str, str], key_path: Path, known_hosts: Path, sql: str) -> str:
    if not key_path.is_file():
        raise ValueError("SSH private key was not found")
    if not known_hosts.is_file():
        raise ValueError("SSH known_hosts file was not found; pin the EC2 host before connecting")
    remote_command = REMOTE_TEMPLATE.format(sql=shlex.quote(sql))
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
        input=mysql_defaults(settings),
        capture_output=True,
        text=True,
        timeout=60,
        check=False,
    )
    if result.returncode:
        error = result.stderr.strip() or "remote MySQL command failed"
        for sensitive in (settings["db password"], settings["db username"], database_host(settings)):
            if sensitive:
                error = error.replace(sensitive, "[REDACTED]")
        raise RuntimeError(f"Production database operation failed (exit {result.returncode}): {error}")
    return result.stdout.strip()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--resources", type=Path, default=DEFAULT_RESOURCES)
    parser.add_argument("--ssh-key", type=Path)
    parser.add_argument("--known-hosts", type=Path, default=Path.home() / ".ssh" / "known_hosts")
    parser.add_argument("--apply", action="store_true", help="create the database if absent and grant access")
    parser.add_argument("--confirm-production", action="store_true")
    args = parser.parse_args()
    if args.apply != args.confirm_production:
        parser.error("--apply and --confirm-production must be supplied together")

    settings = load_resources(args.resources)
    key_path = args.ssh_key or (Path(os.environ["SSH_KEY"]) if os.environ.get("SSH_KEY") else None)
    if key_path is None:
        configured_key = Path(settings.get("ssh key path", "")).expanduser()
        key_path = configured_key if configured_key.is_file() else DEFAULT_SSH_KEY

    if args.apply:
        result = run_mysql(settings, key_path, args.known_hosts, PROVISION_SQL)
        lines = result.splitlines()
        if not lines or lines[0] != "1" or not has_required_grant(result):
            raise RuntimeError("Provisioning did not verify the bingo database and its required schema grant")
        print("Production database bingo exists and the configured account's database-scoped grant is verified.")
    else:
        result = run_mysql(settings, key_path, args.known_hosts, READINESS_SQL)
        lines = result.splitlines()
        if not lines or lines[0] not in ("0", "1"):
            raise RuntimeError("Could not verify the production database state")
        if lines[0] == "0":
            print("Production database bingo does not exist; no changes were made.")
            print("To create it and grant schema privileges, rerun with --apply --confirm-production.")
        elif has_required_grant(result):
            print("Production database bingo exists and the configured account's database-scoped grant is verified.")
        else:
            print("Production database bingo exists, but its required database-scoped grant is missing.")
            print("To grant schema privileges, rerun with --apply --confirm-production.")


if __name__ == "__main__":
    main()
