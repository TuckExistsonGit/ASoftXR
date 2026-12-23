# re-encode Apple's own XML entitlements as DER and compare with the DER blob beside them
import sys,os,struct; sys.path.insert(0,'/mnt/d/ios7/tools'); import resign7
ok=bad=0
for r,_,f in os.walk(sys.argv[1]):
    for n in f:
        p=os.path.join(r,n)
        try:
            if os.path.islink(p) or os.path.getsize(p)>30<<20: continue
            d=open(p,'rb').read()
        except OSError: continue
        if d[:4]!=b'\xcf\xfa\xed\xfe': continue
        i=d.find(b'\xfa\xde\x0c\xc0')
        while i>=0:
            s=resign7.parse_superblob(d[i:])
            if s and 5 in s and 7 in s:
                try: m=resign7.der_entitlements(s[5])==s[7]
                except Exception as e: m=False; print(p,e)
                ok+=m; bad+=not m
                if not m and bad<4: print(p,'\n want',s[7][:70].hex(),'\n have',resign7.der_entitlements(s[5])[:70].hex())
                break
            i=d.find(b'\xfa\xde\x0c\xc0',i+4)
        if ok+bad>=int(sys.argv[2]): print('ok',ok,'bad',bad); sys.exit()
print('ok',ok,'bad',bad)
