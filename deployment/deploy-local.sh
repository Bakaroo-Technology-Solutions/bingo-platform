#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/deployment/lib/common.sh"

case "${1:-}" in
  --help|-h)
    cat <<'EOF'
Usage: deployment/deploy-local.sh [--check]

Build and run the backend and Admin frontend locally. Ctrl+C stops both.
Stops existing listeners on ports 8080 and 3000 before building.
  Backend: http://localhost:8080 (dev profile)
  Admin:   http://localhost:3000
  MySQL:   localhost:3307/bingotest (existing schema and account required)

Configure credentials and JWT_SECRET in bingo-backend/.env, using .env.example.
--check checks prerequisites and ports without building or starting services.
Requires Java 25+, Maven 3.9+, Node >=22.13.0 <23, npm 10+, Python 3, lsof.
EOF
    exit 0 ;;
  ""|--check) ;;
  *) die "Unknown argument: $1 (use --help)" ;;
esac
[[ $# -le 1 ]] || die "Too many arguments (use --help)"

for tool in java mvn node npm python3 lsof; do require_command "$tool"; done
[[ -f "$ROOT/bingo-backend/.env" ]] || die "Copy bingo-backend/.env.example to bingo-backend/.env and configure local credentials and JWT_SECRET."
node -e 'const [major, minor] = process.versions.node.split(".").map(Number); if (major !== 22 || minor < 13) { console.error("ERROR: Admin requires Node >=22.13.0 <23; found " + process.version); process.exit(1); }'

# Check MySQL connectivity and release only the two application ports.
# --check is read-only and never signals any process.
python3 - "${1:-}" <<'PY'
import os
import signal
import socket
import subprocess
import sys
import time

def listeners(port):
    result = subprocess.run(
        ["lsof", "-nP", "-t", f"-iTCP:{port}", "-sTCP:LISTEN"],
        capture_output=True, text=True,
    )
    if result.returncode not in (0, 1):
        sys.exit(f"ERROR: Could not inspect port {port}: {result.stderr.strip()}")
    return {int(pid) for pid in result.stdout.split()}

def occupied(port):
    for host in ("127.0.0.1", "::1"):
        try:
            with socket.create_connection((host, port), timeout=0.5):
                return True
        except OSError:
            pass
    return bool(listeners(port))

def release_port(port):
    pids = listeners(port)
    if not pids:
        if occupied(port):
            sys.exit(f"ERROR: Port {port} is occupied by a process hidden from this user. Stop it with administrator privileges.")
        return
    print(f"Stopping listeners on port {port}: {', '.join(map(str, sorted(pids)))}", flush=True)
    try:
        for pid in pids:
            try:
                os.kill(pid, signal.SIGTERM)
            except ProcessLookupError:
                pass
        deadline = time.monotonic() + 10
        while time.monotonic() < deadline and listeners(port) & pids:
            time.sleep(0.2)
        for pid in listeners(port) & pids:
            try:
                os.kill(pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
    except PermissionError:
        sys.exit(f"ERROR: Cannot stop the listener on port {port}; administrator privileges are required.")
    deadline = time.monotonic() + 5
    while time.monotonic() < deadline:
        if not occupied(port):
            return
        time.sleep(0.2)
    sys.exit(f"ERROR: Port {port} is still occupied, possibly by an automatically restarted service.")

try:
    with socket.create_connection(("localhost", 3307), timeout=3):
        pass
except OSError:
    sys.exit("ERROR: MySQL is not reachable on localhost:3307.")
for port in (8080, 3000):
    if sys.argv[1] == "--check":
        if occupied(port):
            sys.exit(f"ERROR: Port {port} is in use; a normal launch will stop its listener.")
    else:
        release_port(port)
print("Local target: dev profile, MySQL localhost:3307/bingotest, backend :8080, Admin :3000")
PY
[[ "${1:-}" != --check ]] || exit 0

cd "$ROOT/bingo-backend"
# Packaging deliberately skips database-backed tests against the development DB.
mvn -B -Dmaven.test.skip=true package
jars=("$ROOT"/bingo-backend/target/bingo-backend-*.jar)
[[ ${#jars[@]} -eq 1 && -f "${jars[0]}" ]] || die "Expected one backend JAR in bingo-backend/target."
BACKEND_JAR="${jars[0]}"
cd "$ROOT/bingo-admin"
npm ci

# Use process groups so shutdown also stops children such as Vite's esbuild.
exec python3 - "$ROOT" "$BACKEND_JAR" <<'PY'
import os
from pathlib import Path
import signal
import subprocess
import sys
import time
import urllib.error
import urllib.request

root, jar = sys.argv[1:]
processes = []
backend_dir = Path(root) / "bingo-backend"
log_file = Path(os.environ.get("LOG_FILE", "logs/bingo-backend.log"))
if not log_file.is_absolute():
    log_file = backend_dir / log_file
log_file.parent.mkdir(parents=True, exist_ok=True)

def stop(signum, frame):
    raise KeyboardInterrupt

signal.signal(signal.SIGINT, stop)
signal.signal(signal.SIGTERM, stop)
try:
    # Command-line settings override inherited environment and .env values.
    # Spring reads .env as properties; do not execute its contents as shell code.
    processes.append(subprocess.Popen([
        "java", "-jar", jar,
        "--spring.profiles.active=dev",
        "--spring.profiles.include=",
        "--spring.config.import=file:.env[.properties]",
        "--server.address=" + os.environ.get("LOCAL_BACKEND_BIND_ADDRESS", "0.0.0.0"), "--server.port=8080",
        "--spring.datasource.url=jdbc:mysql://localhost:3307/bingotest?createDatabaseIfNotExist=false&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC",
        "--spring.datasource.username=root",
        "--spring.datasource.password=root",
        "--spring.jpa.hibernate.ddl-auto=validate",
        "--app.cors.allowed-origins=http://localhost:3000,http://127.0.0.1:3000",
        "--app.websocket.allowed-origins=http://localhost:3000,http://127.0.0.1:3000",
        "--logging.file.name=" + str(log_file),
    ], cwd=backend_dir, start_new_session=True))
    health_url = "http://127.0.0.1:8080/actuator/health"
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    deadline = time.monotonic() + 120
    while True:
        if processes[0].poll() is not None:
            sys.exit("ERROR: Backend stopped during startup; see output above.")
        try:
            with opener.open(health_url, timeout=2) as response:
                if response.status == 200:
                    break
        except (OSError, urllib.error.URLError):
            pass
        if time.monotonic() >= deadline:
            sys.exit("ERROR: Backend did not become healthy within 120 seconds.")
        time.sleep(1)

    env = dict(os.environ, VITE_API_BASE_URL="http://localhost:8080",
               VITE_DEPLOY_ENVIRONMENT="test")
    processes.append(subprocess.Popen([
        "node", "node_modules/vite/bin/vite.js", "--host", "127.0.0.1",
        "--port", "3000", "--strictPort",
    ], cwd=Path(root) / "bingo-admin", env=env, start_new_session=True))
    print("Backend: http://localhost:8080 | Admin: http://localhost:3000 | Ctrl+C stops both", flush=True)
    while all(process.poll() is None for process in processes):
        time.sleep(1)
    sys.exit("ERROR: A local service stopped; shutting down both services.")
except KeyboardInterrupt:
    print("\nStopping local services.", flush=True)
finally:
    for process in processes:
        try:
            os.killpg(process.pid, signal.SIGTERM)
        except ProcessLookupError:
            pass
    for process in processes:
        try:
            process.wait(timeout=10)
        except subprocess.TimeoutExpired:
            os.killpg(process.pid, signal.SIGKILL)
            process.wait()
PY
