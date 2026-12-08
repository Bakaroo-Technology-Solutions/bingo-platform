#!/usr/bin/env python3
"""Verify that the test app account can reach its pre-provisioned schema over TLS."""
import shlex
import subprocess
import sys
import tempfile
from pathlib import Path


def load_settings(path: Path) -> dict[str, str]:
    settings = {}
    for line in path.read_text().splitlines():
        if not line or line.lstrip().startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        parsed = shlex.split(value)
        if len(parsed) == 1:
            settings[key] = parsed[0]
    return settings


def mysql_defaults(settings: dict[str, str]) -> str:
    required = ("MYSQL_HOST", "MYSQL_USER", "MYSQL_PASSWORD")
    missing = [key for key in required if not settings.get(key)]
    if missing:
        raise ValueError("Missing MySQL settings: " + ", ".join(missing))
    if settings.get("MYSQL_DATABASE") != "bingotest":
        raise ValueError("The test database must use MYSQL_DATABASE=bingotest.")
    if settings.get("MYSQL_SSL_MODE") != "VERIFY_IDENTITY":
        raise ValueError("The test database connection must use MYSQL_SSL_MODE=VERIFY_IDENTITY.")
    if settings.get("MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL") != "false":
        raise ValueError("The test database connection must disable public-key retrieval.")
    if any(
        character in settings[key]
        for key in required
        for character in ("\0", "\n", "\r")
    ):
        raise ValueError("MySQL host, username, and password must be single-line values.")
    port = settings.get("MYSQL_PORT", "3306")
    if not port.isdecimal() or not 1 <= int(port) <= 65535:
        raise ValueError("MYSQL_PORT must be a valid TCP port.")

    def option(value: str) -> str:
        return '"' + value.replace("\\", "\\\\").replace('"', '\\"') + '"'

    return "\n".join(
        [
            "[client]",
            "protocol=tcp",
            f"host={option(settings['MYSQL_HOST'])}",
            f"port={port}",
            f"user={option(settings['MYSQL_USER'])}",
            f"password={option(settings['MYSQL_PASSWORD'])}",
            "ssl-mode=VERIFY_IDENTITY",
            "ssl-ca=/etc/bingo/database-ca-bundle.pem",
            "database=bingotest",
            "",
        ]
    )


def verify_database(defaults_file: str) -> None:
    result = subprocess.run(
        [
            "mysql",
            f"--defaults-extra-file={defaults_file}",
            "--batch",
            "--skip-column-names",
            "--execute",
            "SELECT DATABASE();",
        ],
        text=True,
        capture_output=True,
        check=True,
    )
    if result.stdout.strip() != "bingotest":
        raise ValueError("MySQL did not select the expected bingotest schema.")


def main() -> None:
    if len(sys.argv) != 2:
        raise SystemExit("Usage: verify-test-database.py BACKEND_ENV_FILE")
    try:
        defaults_content = mysql_defaults(load_settings(Path(sys.argv[1])))
        with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", delete=False) as defaults:
            defaults.write(defaults_content)
            defaults_path = defaults.name
        Path(defaults_path).chmod(0o600)
        try:
            verify_database(defaults_path)
        finally:
            Path(defaults_path).unlink(missing_ok=True)
    except subprocess.CalledProcessError as error:
        detail = (error.stderr or "").strip() or str(error)
        raise SystemExit(
            "Test schema must be pre-provisioned with app-account access: " + detail
        ) from error
    except (OSError, ValueError) as error:
        raise SystemExit(f"Test schema must be pre-provisioned with app-account access: {error}") from error


if __name__ == "__main__":
    main()
