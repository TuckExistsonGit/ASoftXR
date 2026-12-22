# watch7.sh RUN [lines] [egrep to drop] : wait (<100 s) for a panic / the end / 400 new lines, then show what is new
L=/mnt/ios7-run/$1/xnuhost.log; M=/tmp/w7.$1
for i in $(seq 34); do
  if [ -f $L ]; then grep -aqE 'panic\(|xnuhost I exit' $L && break
    n=$(grep -ac "" $L); [ -f $M ] && [ $((n-$(cat $M))) -gt 400 ] && break
    [ ! -f $M ] && grep -aq "attempting to load /sbin/launchd" $L && { sleep 25; break; }; fi
  sleep 3
done
[ -f $L ] || { echo "not started"; exit; }
from=$(cat $M 2>/dev/null || grep -an "attempting to load /sbin/launchd" $L | cut -d: -f1); from=${from:-1}
grep -ac "" $L > $M
tail -n +$from $L | grep -avE "perf:|timer:|timer interr|emulated|xnuhost I (memory|cpu|  )|frame 0x|sheng-ubt|sheng-exc: (x[0-9]+=|far|par)|oneios-mem|asoft-pressure${3:+|$3}" | sed 's/^\[ *\([0-9.]*\)\] guest  */\1 /' | cut -c1-200 | tail -${2:-90}
