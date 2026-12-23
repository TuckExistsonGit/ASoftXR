# st7.sh RUN : one screen about a running boot
L=/mnt/ios7-run/$1/xnuhost.log; [ -f $L ] || { echo not started; exit; }
grep -aE "panic\(|corruption" $L | head -3 | cut -c1-200
echo "exec $(grep -ac 'asoft-exec:' $L), exits $(grep -ac 'asoft-exit: ' $L), AMFI refusals $(grep -ac 'could not be validated' $L)"
grep -a "asoft-exit: " $L | sed 's/.*asoft-exit: //' | awk '{k=$1; sub(/\[.*/,"",k); n[k]++; if(!(k in s)) s[k]=substr($0,1,190)} END{for(k in s) print n[k]"x "s[k]}' | sort -rn | head -${2:-45}
