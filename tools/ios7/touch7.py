#!/usr/bin/env python3
"""touch7.py RUN: waits for a full picture in the recorder's log (the lock screen), slides to unlock through session/input.sock as the app does, taps, and asks run7h.sh
to stop. The steps after the first picture: argv[2:] of "swipe X0 Y0 X1 Y1 MS", "tap X Y", "wait S", "home" (none on this device: skipped)."""
import re,socket,struct,sys,time
run=sys.argv[1]; steps=sys.argv[2:] or ["wait 8","swipe 90 975 600 975 700","wait 25","swipe 90 975 600 975 1500","wait 25"]
log=f"/mnt/d/ios7/hosted/shots/{run}.log"; end=time.time()+1500
def colours():
    try: return [int(x) for x in re.findall(r", (\d+) colours sampled",open(log).read())]
    except OSError: return []
def lit():      # the lock screen's light goes on (backboardd's own log, PROBE=1 only): it goes dark 12 s after it if nobody touches it
    try: d=open(f"/mnt/ios7-run/{run}/xnuhost.log","rb").read()
    except OSError: return False
    if steps[0]=="live": return b"a7gl: SpringBoard" in d
    return b"Setting backlight factor: 1.0" in d[max(0,d.find(b"a7gl: SpringBoard")):] and b"a7gl: SpringBoard" in d
while time.time()<end and not (lit() if steps[0] in ("early","live") else any(c>2000 for c in colours())): time.sleep(.3)
if time.time()>=end: sys.exit("no picture")
s=socket.socket(socket.AF_UNIX,socket.SOCK_SEQPACKET); s.connect(f"/mnt/ios7-run/{run}/session/input.sock")
def frame(*ev): s.send(b"XHI1"+struct.pack("<II",len(ev),0)+b"".join(struct.pack("<HHi",*e) for e in ev))
tid=1
def down(x,y):
    global tid; tid+=1; frame((3,0x2f,0),(3,0x39,tid),(3,0x35,x),(3,0x36,y),(1,0x14a,1),(0,0,0))
def move(x,y): frame((3,0x2f,0),(3,0x35,x),(3,0x36,y),(0,0,0))
def up(): frame((3,0x2f,0),(3,0x39,-1),(1,0x14a,0),(0,0,0))
t0=time.time()
def lines():      # "live": the steps come from D:\\ios7\\hosted\\cmd7.txt, line by line as they are added, until "stop"
    n=0
    while time.time()<end:
        try: L=open("/mnt/d/ios7/hosted/cmd7.txt").read().split("\n")[:-1]
        except OSError: L=[]
        if len(L)>n:
            n+=1
            if L[n-1].strip()=="stop": return
            if L[n-1].strip(): yield L[n-1].strip()
        else: time.sleep(.2)
for st in (lines() if steps[0]=="live" else steps):
    w=st.split(); a=[(float if w[0]=="wait" else int)(v) for v in w[1:]]; print("%6.1f"%(time.time()-t0),st,flush=True)
    if w[0]=="wait": time.sleep(a[0])
    if w[0]=="tap": down(*a[:2]); time.sleep(.15); up()
    if w[0]=="swipe":
        n=max(2,a[4]//(a[5] if len(a)>5 else 33)); down(a[0],a[1])
        for i in range(1,n+1): time.sleep(a[4]/n/1000); move(a[0]+(a[2]-a[0])*i//n,a[1]+(a[3]-a[1])*i//n)
        time.sleep(.05); up()
    if w[0]=="wake":                                  # the side key, only when the last picture is the dark screen
        c=colours()
        if c and c[-1]<3: print("       dark: side key",flush=True); frame((1,116,1),(0,0,0)); time.sleep(.12); frame((1,116,0),(0,0,0)); time.sleep(6)
    if w[0]=="key": frame((1,a[0],1),(0,0,0)); time.sleep(.1); frame((1,a[0],0),(0,0,0))
open("/tmp/stop7","w").close()
