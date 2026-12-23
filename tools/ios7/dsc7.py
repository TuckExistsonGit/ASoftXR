#!/usr/bin/env python3
"""iOS 7 arm64 dyld cache reader: images, segments, symbols, bytes by address. Import, or: dsc7.py CACHE images|sym IMG|svc"""
import struct, sys, mmap, bisect
class Cache:
    def __init__(s, path):
        f=open(path,'rb'); s.d=mmap.mmap(f.fileno(),0,access=mmap.ACCESS_READ)
        mo,mc,io,ic=struct.unpack_from('<IIII',s.d,16)
        s.maps=[struct.unpack_from('<QQQII',s.d,mo+32*i) for i in range(mc)]
        s.images=[]
        for i in range(ic):
            a,_,_,po,_=struct.unpack_from('<QQQII',s.d,io+32*i)
            s.images.append((a,s.cstr(po)))
    def cstr(s,o): return s.d[o:s.d.find(b'\0',o)].decode('utf8','replace')
    def off(s,va):
        for a,sz,fo,_,_ in s.maps:
            if a<=va<a+sz: return fo+va-a
        return None
    def rd(s,va,n):
        o=s.off(va); return s.d[o:o+n] if o is not None else None
    def q(s,va): return struct.unpack('<Q',s.rd(va,8))[0]
    def u(s,va): return struct.unpack('<I',s.rd(va,4))[0]
    def strva(s,va):
        o=s.off(va); return s.cstr(o) if o is not None else None
    def find(s,name): return [i for i in s.images if i[1].endswith(name)][0]
    def lcs(s,base):
        o=s.off(base); n=struct.unpack_from('<I',s.d,o+16)[0]; p=o+32
        for _ in range(n):
            c,z=struct.unpack_from('<II',s.d,p); yield c,p; p+=z
    def sects(s,base):
        r=[]
        for c,p in s.lcs(base):
            if c==0x19:
                ns=struct.unpack_from('<I',s.d,p+64)[0]
                for i in range(ns):
                    q=p+72+80*i
                    r.append((s.d[q+16:q+32].rstrip(b'\0').decode(),s.d[q:q+16].rstrip(b'\0').decode())+struct.unpack_from('<QQ',s.d,q+32)+struct.unpack_from('<IIIIIII',s.d,q+48))
        return r
    def syms(s,base,undef=False):
        r=[]
        for c,p in s.lcs(base):
            if c==2:
                so,n,st,_=struct.unpack_from('<IIII',s.d,p+8)
                for i in range(n):
                    x,t,sc,de,v=struct.unpack_from('<IBBHQ',s.d,so+16*i)
                    if undef:
                        if t&0xe==0: r.append(s.cstr(st+x))
                    elif t&0xe==0xe and not t&0xe0: r.append((v,s.cstr(st+x)))
        # local symbols area
        lo,ls=struct.unpack_from('<QQ',s.d,0x48)
        if not undef and lo and lo<len(s.d) and ls:
            no,nc,sto,sts,eo,ec=struct.unpack_from('<IIIIII',s.d,lo)
            fo=s.off(base)
            for i in range(ec):
                do,ns,nn=struct.unpack_from('<III',s.d,lo+eo+12*i)
                if do==fo:
                    for k in range(ns,ns+nn):
                        x,t,sc,de,v=struct.unpack_from('<IBBHQ',s.d,lo+no+16*k)
                        if t&0xe==0xe and not t&0xe0: r.append((v,s.cstr(lo+sto+x)))
        return r if undef else sorted(set(r))
if __name__=='__main__':
    c=Cache(sys.argv[1]); w=sys.argv[2]
    if w=='images':
        for a,n in c.images: print(hex(a),n)
    elif w=='sym':
        for v,n in c.syms(c.find(sys.argv[3])[0]): print(hex(v),n)
    elif w=='svc':
        out={}
        for a,n in c.images:
            for se in c.sects(a):
                if se[1]!='__text': continue
                b=c.rd(se[2],se[3]); i=b.find(b'\x01\x10\x00\xd4')
                if i<0: continue
                sy=c.syms(a); ks=[v for v,_ in sy]
                while i>=0:
                    if i%4==0:
                        num=None
                        for j in range(1,8):
                            w0=struct.unpack_from('<I',b,i-4*j)[0]
                            if w0&0xffe0001f==0xd2800010: num=(w0>>5)&0xffff;break
                            if w0&0xffe0001f==0x92800010: num=-((w0>>5)&0xffff)-1;break
                        k=bisect.bisect_right(ks,se[2]+i)-1
                        out.setdefault((num if num is not None else 99999),[]).append(n.split('/')[-1]+':'+(sy[k][1] if k>=0 else '?'))
                    i=b.find(b'\x01\x10\x00\xd4',i+1)
        for k in sorted(out): print(k,' '.join(sorted(set(out[k]))))
