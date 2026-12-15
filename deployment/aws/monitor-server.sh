#!/usr/bin/env bash
set -euo pipefail
umask 077

usage() {
  echo "Usage: $(basename "$0") <ssh-target> [interval-seconds] [systemd-service] [csv-file]" >&2
  echo "Set BINGO_SERVER_SSH_KEY to a private key path if it is not available through ssh-agent or ~/.ssh/config." >&2
}

target="${1:-}"
interval="${2:-5}"
service="${3:-bingo-backend}"
output="${4:-${TMPDIR:-/tmp}/bingo-server-metrics-$(date -u +%Y%m%dT%H%M%SZ).csv}"

if [[ -z "$target" || "$target" == -* ]]; then
  usage
  exit 64
fi
if [[ ! "$interval" =~ ^([1-9]|[1-5][0-9]|60)$ ]]; then
  echo 'Interval must be between 1 and 60 seconds.' >&2
  exit 64
fi
if [[ ! "$service" =~ ^[A-Za-z0-9_.@:-]+$ ]]; then
  echo 'Invalid systemd service name.' >&2
  exit 64
fi
if ! command -v ssh >/dev/null 2>&1 || ! command -v awk >/dev/null 2>&1; then
  echo 'Missing prerequisite: ssh and awk are required.' >&2
  exit 1
fi
if [[ -n "${BINGO_SERVER_SSH_KEY:-}" && ! -f "$BINGO_SERVER_SSH_KEY" ]]; then
  echo 'BINGO_SERVER_SSH_KEY must point to an existing private key file.' >&2
  exit 1
fi
if [[ -e "$output" || -L "$output" ]]; then
  echo "Refusing to overwrite existing metrics file: $output" >&2
  exit 1
fi

mkdir -p "$(dirname "$output")"
ssh_options=(-T -o BatchMode=yes -o ConnectTimeout=10 -o StrictHostKeyChecking=yes)
if [[ -n "${BINGO_SERVER_SSH_KEY:-}" ]]; then
  ssh_options+=(-i "$BINGO_SERVER_SSH_KEY")
fi

printf 'Sampling %s on %s every %s seconds. Press Ctrl+C to stop.\nCSV: %s\n' \
  "$service" "$target" "$interval" "$output" >&2

ssh "${ssh_options[@]}" "$target" bash -s -- "$interval" "$service" <<'REMOTE' | tee "$output" | awk -F, '
    NR == 1 { next }
    {
      backend_cpu = ($7 == "" ? "n/a" : $7 "%")
      backend_rss = ($8 == "" ? "n/a" : $8)
      printf "%s | host CPU %s%% | RAM %s%% (%s/%s MiB) | backend CPU %s | RSS %s MiB\n",
        $1, $2, $3, $4, $5, backend_cpu, backend_rss
      fflush()
    }
  '
set -euo pipefail
python3 - "$1" "$2" <<'PY'
import csv
import os
import subprocess
import sys
import time
from datetime import datetime, timezone

interval = int(sys.argv[1])
service = sys.argv[2]
ticks_per_second = os.sysconf("SC_CLK_TCK")
cpu_count = os.cpu_count() or 1


def read_cpu_counters():
    with open("/proc/stat", encoding="ascii") as source:
        counters = [int(value) for value in source.readline().split()[1:9]]
    return sum(counters), counters[3] + counters[4]


def read_memory():
    values = {}
    with open("/proc/meminfo", encoding="ascii") as source:
        for line in source:
            key, value = line.split(":", 1)
            if key in {"MemTotal", "MemAvailable"}:
                values[key] = int(value.split()[0])
    total = values["MemTotal"]
    available = values["MemAvailable"]
    used = total - available
    return used, total, used * 100 / total


def read_service_pid():
    value = subprocess.check_output(
        ["systemctl", "show", "--property=MainPID", "--value", service],
        text=True,
    ).strip()
    pid = int(value)
    return pid or None


def read_process_ticks(pid):
    if pid is None:
        return None
    try:
        with open(f"/proc/{pid}/stat", encoding="ascii") as source:
            stat = source.read()
        fields = stat[stat.rfind(")") + 2 :].split()
        return int(fields[11]) + int(fields[12])
    except FileNotFoundError:
        return None


def read_process_rss_mib(pid):
    if pid is None:
        return None
    try:
        with open(f"/proc/{pid}/status", encoding="ascii") as source:
            for line in source:
                if line.startswith("VmRSS:"):
                    return int(line.split()[1]) / 1024
    except FileNotFoundError:
        return None
    return None


def formatted(value):
    return "" if value is None else f"{value:.1f}"


writer = csv.writer(sys.stdout, lineterminator="\n")
writer.writerow(
    [
        "timestamp_utc",
        "host_cpu_percent",
        "host_memory_used_percent",
        "host_memory_used_mib",
        "host_memory_total_mib",
        "backend_pid",
        "backend_cpu_percent_of_host",
        "backend_rss_mib",
    ]
)
sys.stdout.flush()

previous_cpu = read_cpu_counters()
previous_pid = read_service_pid()
previous_process_ticks = read_process_ticks(previous_pid)
previous_time = time.monotonic()

try:
    while True:
        time.sleep(interval)
        current_time = time.monotonic()
        elapsed = current_time - previous_time
        current_cpu = read_cpu_counters()
        current_pid = read_service_pid()
        current_process_ticks = read_process_ticks(current_pid)

        total_delta = current_cpu[0] - previous_cpu[0]
        idle_delta = current_cpu[1] - previous_cpu[1]
        host_cpu = 100 * (total_delta - idle_delta) / total_delta if total_delta else 0

        used_memory, total_memory, used_percent = read_memory()
        process_cpu = None
        if (
            current_pid is not None
            and current_pid == previous_pid
            and current_process_ticks is not None
            and previous_process_ticks is not None
        ):
            process_cpu = (
                100
                * (current_process_ticks - previous_process_ticks)
                / ticks_per_second
                / elapsed
                / cpu_count
            )

        writer.writerow(
            [
                datetime.now(timezone.utc).isoformat(timespec="seconds"),
                formatted(host_cpu),
                formatted(used_percent),
                formatted(used_memory / 1024),
                formatted(total_memory / 1024),
                current_pid or "",
                formatted(process_cpu),
                formatted(read_process_rss_mib(current_pid)),
            ]
        )
        sys.stdout.flush()
        previous_cpu = current_cpu
        previous_pid = current_pid
        previous_process_ticks = current_process_ticks
        previous_time = current_time
except KeyboardInterrupt:
    pass
PY
REMOTE
