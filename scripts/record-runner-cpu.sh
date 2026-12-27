#!/usr/bin/env bash
# Best-effort cumulative Linux CPU accounting. Never print process arguments or cgroup paths.
set -u
proc_root="${1:-/proc}"
cgroup_root="${2:-/sys/fs/cgroup}"
getconf CLK_TCK 2>/dev/null | awk '$1 ~ /^[0-9]+$/ && NF==1 {print "cpu_clock_ticks_per_second=" $1}' || true
awk '/^cpu[[:space:]]/ && NF>=9 {
    for(i=2;i<=9;i++) if($i !~ /^[0-9]+$/) exit
    printf "cpu_host user_ticks=%s nice_ticks=%s system_ticks=%s idle_ticks=%s iowait_ticks=%s irq_ticks=%s softirq_ticks=%s steal_ticks=%s\n",$2,$3,$4,$5,$6,$7,$8,$9
    exit
}' "$proc_root/stat" 2>/dev/null || true
# Actual cgroup v2 path used only for local lookup; ancestors may enforce quotas.
relative="$(awk -F: '$1=="0" && $2=="" {print substr($0,4);exit}' "$proc_root/self/cgroup" 2>/dev/null || true)"
if [[ "$relative" == /* && "$relative" != *"/../"* && "$relative" != */.. && "$relative" != *"/./"* && "$relative" != */. ]]; then
    relative="${relative%/}"
    depth=0
    while (( depth < 16 )); do
        directory="$cgroup_root$relative"
        if [[ -r "$directory/cpu.max" ]]; then
            awk -v depth="$depth" 'NF==2 && ($1=="max" || $1 ~ /^[0-9]+$/) && $2 ~ /^[0-9]+$/ {
                printf "cpu_cgroup depth=%d quota_usec=%s period_usec=%s\n", depth, ($1=="max"?"-1":$1), $2
            }' "$directory/cpu.max" 2>/dev/null || true
        fi
        if [[ -r "$directory/cpu.stat" ]]; then
            awk -v depth="$depth" 'NF==2 && $1 ~ /^(usage_usec|user_usec|system_usec|nr_periods|nr_throttled|throttled_usec)$/ && $2 ~ /^[0-9]+$/ {
                printf "cpu_cgroup depth=%d %s=%s\n", depth,$1,$2
            }' "$directory/cpu.stat" 2>/dev/null || true
        fi
        [[ -z "$relative" ]] && break
        relative="${relative%/*}"
        ((depth+=1))
    done
fi
# Process CPU and elapsed seconds are cumulative. Filter names; never print them.
ps -eo pid=,ppid=,etimes=,cputimes=,comm= 2>/dev/null | awk '$5=="java" && NF==5 && $1 ~ /^[0-9]+$/ && $2 ~ /^[0-9]+$/ && $3 ~ /^[0-9]+$/ && $4 ~ /^[0-9]+$/ {
    printf "cpu_java pid=%s ppid=%s elapsed_seconds=%s cpu_seconds=%s\n",$1,$2,$3,$4
}' || true
