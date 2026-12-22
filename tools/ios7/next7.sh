# next7.sh RUN [boot args]: stop the running boot (mine, by its own pid) and start the next one with the current patches
p=$(pgrep -f 'ios7/qemu-aarch64 -cpu cortex-a710' | head -1); [ -n "$p" ] && kill -TERM $p && for i in $(seq 12); do kill -0 $p 2>/dev/null || break; sleep 1; done
rm -f /tmp/stop7 /tmp/w7.$1; cd /mnt/d/ios7/tools; TIMEOUT=${TIMEOUT:-420} bash go7.sh "$@"
