#!/usr/bin/env bash
set -euo pipefail
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/proc/self" "$tmp/cgroup/PRIVATE_PATH/leaf" "$tmp/no-proc" "$tmp/no-cgroup" "$tmp/bin"
printf 'cpu 10 2 3 4 5 6 7 8 9 10\ncpu0 1 1 1 1\n' > "$tmp/proc/stat"
printf '0::/PRIVATE_PATH/leaf\n' > "$tmp/proc/self/cgroup"
printf 'max 100000\n' > "$tmp/cgroup/PRIVATE_PATH/leaf/cpu.max"
printf 'usage_usec 123\nnr_periods 9\nnr_throttled 2\nthrottled_usec 77\nsecret_field DO_NOT_EXPORT\n' > "$tmp/cgroup/PRIVATE_PATH/leaf/cpu.stat"
printf '200000 100000\n' > "$tmp/cgroup/PRIVATE_PATH/cpu.max"
printf 'usage_usec 400\nsystem_usec 20\n' > "$tmp/cgroup/PRIVATE_PATH/cpu.stat"
printf 'bad PRIVATE_VALUE\n' > "$tmp/cgroup/cpu.max"
cat > "$tmp/bin/ps" <<'PSFIXTURE'
#!/bin/sh
printf '%s\n' '12 1 20 33 java' '13 1 22 4 DO_NOT_EXPORT' '14 1 22 PRIVATE_VALUE java' '15 1 1 1 java extra'
PSFIXTURE
chmod +x "$tmp/bin/ps"
a="$(PATH="$tmp/bin:$PATH" bash "$repo_root/scripts/record-runner-cpu.sh" "$tmp/proc" "$tmp/cgroup")"
grep -Fxq 'cpu_host user_ticks=10 nice_ticks=2 system_ticks=3 idle_ticks=4 iowait_ticks=5 irq_ticks=6 softirq_ticks=7 steal_ticks=8' <<<"$a"
grep -Fxq 'cpu_cgroup depth=0 quota_usec=-1 period_usec=100000' <<<"$a"
grep -Fxq 'cpu_cgroup depth=0 throttled_usec=77' <<<"$a"
grep -Fxq 'cpu_cgroup depth=1 quota_usec=200000 period_usec=100000' <<<"$a"
grep -Fxq 'cpu_cgroup depth=1 usage_usec=400' <<<"$a"
grep -Fxq 'cpu_java pid=12 ppid=1 elapsed_seconds=20 cpu_seconds=33' <<<"$a"
if grep -Eq 'PRIVATE_PATH|PRIVATE_VALUE|DO_NOT_EXPORT|pid=(13|14|15)|depth=2 quota' <<<"$a"; then exit 1; fi
a="$(PATH="$tmp/bin:$PATH" bash "$repo_root/scripts/record-runner-cpu.sh" "$tmp/no-proc" "$tmp/no-cgroup")"
if grep -Eq '^cpu_(host|cgroup) ' <<<"$a"; then exit 1; fi
printf '0::/../PRIVATE_PATH\n' > "$tmp/proc/self/cgroup"
a="$(PATH="$tmp/bin:$PATH" bash "$repo_root/scripts/record-runner-cpu.sh" "$tmp/proc" "$tmp/cgroup")"
if grep -Eq '^cpu_cgroup ' <<<"$a"; then exit 1; fi
echo 'PASS: cumulative CPU accounting, ancestor quotas, process allowlist, malformed/missing inputs and path exclusion'
