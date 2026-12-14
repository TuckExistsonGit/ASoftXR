# test only: every 5 s one line with the VM's RAM (MemAvailable of MemTotal, MiB); ends with run.sh's shell
( while kill -0 $$ 2> /dev/null; do awk '/^MemTotal/ {t=$2} /^MemAvailable/ {a=$2} END {printf "ASOFT: memsample %d %d\n", a/1024, t/1024}' /proc/meminfo; sleep 5 > /dev/null 2>&1; done ) &
