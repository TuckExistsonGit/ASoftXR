import struct,sys
def dump(p):
    f=open(p,'rb'); best=None; f.seek(0); nx=f.read(4096)
    desc_blocks,data_blocks=struct.unpack_from('<II',nx,104); desc,data=struct.unpack_from('<QQ',nx,112)
    for i in range(desc_blocks&0x7fffffff):
        f.seek((desc+i)*4096); b=f.read(4096)
        if b[32:36]==b'NXSB':
            x=struct.unpack_from('<Q',b,16)[0]
            if best is None or x>best[0]: best=(x,b)
    x,nx=best; sm=struct.unpack_from('<Q',nx,152)[0]
    r={'xid':x,'blocks':struct.unpack_from('<Q',nx,40)[0],'desc_blocks':desc_blocks,'data_blocks':data_blocks}
    for i in range(desc_blocks&0x7fffffff):
        f.seek((desc+i)*4096); b=f.read(4096); t=struct.unpack_from('<I',b,24)[0]
        if t&0xffff==0xc and struct.unpack_from('<Q',b,16)[0]==x:
            n=struct.unpack_from('<I',b,36)[0]
            for k in range(n):
                ty,st,sz,pad,fs,oid,pa=struct.unpack_from('<IIIIQQQ',b,40+40*k)
                r[f'map{k}']=(hex(ty),hex(st),sz,hex(oid),pa)
                if ty&0xffff==5: spa,ssz=pa,sz
    f.seek(spa*4096); s=f.read(ssz); g=lambda fm,o: struct.unpack_from('<'+fm,s,o)
    r['bs,bpc,cpc,cpcab']=g('4I',32)
    r['dev0']=g('QQIIQIIQ',48); r['dev1']=g('QQIIQIIQ',96)
    r['flags,txmul']=g('II',144); r['ip_blocks']=g('Q',152)[0]; r['ip_bm_size,count']=g('II',160); r['ip_bm_base,ip_base']=g('QQ',168); r['fs_res']=g('QQ',184)
    for i in range(3): r[f'fq{i}']=g('QQQHHIQ',200+40*i)
    r['ip_bm head,tail']=g('HH',320); r['offs xid,bm,next']=g('III',324); r['ver,size']=g('II',336)
    r['size']=ssz; r['dz']=[g('QQQHHI',344+0x20*i) for i in range(2)]
    o=r['offs xid,bm,next']; r['xids']=g('4Q',o[0]); r['bms']=g('4Q',o[1]); r['next']=g('16H',o[2]); r['cib0']=g('2Q',r['dev0'][5]) if r['dev0'][5]<ssz else None
    r['nx eph,flags']=(struct.unpack_from('<QQQQ',nx,48),); r['nx tail']=struct.unpack_from('<8I',nx,136)
    return r
a,b=dump(sys.argv[1]),dump(sys.argv[2])
for k in list(dict.fromkeys(list(a)+list(b))): print(('  ' if a.get(k)==b.get(k) else '* ')+k,'|',a.get(k),'|',b.get(k))
