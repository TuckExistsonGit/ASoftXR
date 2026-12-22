#!/usr/bin/env python3
"""test_props.py: props.c on the host: what a serializer written after OSSerializeBinary.cpp makes comes back the same from the XML; damaged input is refused."""
import ctypes,os,plistlib,random,struct,subprocess,sys
here=os.path.dirname(os.path.abspath(__file__)); so="/tmp/a7props.so"
subprocess.check_call(["clang-18","-shared","-fPIC","-O1","-fsanitize=undefined","-fsanitize-trap=undefined","-DA7_TEST","-Wall","-Wextra",here+"/props.c","-o",so])
L=ctypes.CDLL(so); L.a7_test.restype=ctypes.c_uint32
class Self: pass                                  # "this dictionary itself": a property that may not be read
def ser(o):
    out=bytearray(struct.pack("<I",0xd3)); seen={}; tags=0; stack=[]
    def put(o,end,key=False):
        nonlocal tags
        e=0x80000000 if end else 0
        k=("d",stack[-1]) if o is Self else ("s",key,o) if isinstance(o,(str,bytes,bool)) else ("n",o) if isinstance(o,int) else ("o",id(o))
        if isinstance(o,(bool,bytes)): k=(type(o).__name__,o)
        if o is Self: out.extend(struct.pack("<I",0x0c000000|stack[-1]|e)); return
        if k in seen: out.extend(struct.pack("<I",0x0c000000|seen[k]|e)); return
        seen[k]=tags; me=tags; tags+=1
        if isinstance(o,dict):
            out.extend(struct.pack("<I",0x01000000|len(o)|e)); stack.append(me)
            for i,(a,b) in enumerate(o.items()): put(a,False,True); put(b,i==len(o)-1)
            stack.pop()
        elif isinstance(o,list):
            out.extend(struct.pack("<I",0x02000000|len(o)|e)); stack.append(me)
            for i,b in enumerate(o): put(b,i==len(o)-1)
            stack.pop()
        elif isinstance(o,bool): out.extend(struct.pack("<I",0x0b000000|o|e))
        elif isinstance(o,int): out.extend(struct.pack("<IQ",0x04000000|64|e,o))
        else:
            b=o if isinstance(o,bytes) else o.encode()+(b"\0" if key else b""); t=0x0a000000 if isinstance(o,bytes) else 0x08000000 if key else 0x09000000
            out.extend(struct.pack("<I",t|len(b)|e)+b+b"\0"*(-len(b)%4))
    put(o,True); return bytes(out)
def conv(b):
    t=(ctypes.c_uint32*(len(b)//4+1))(); n=L.a7_test(b,len(b),t,None)
    if not n: return None
    o=ctypes.create_string_buffer(n+8); o.raw=b"\xaa"*(n+8); assert L.a7_test(b,len(b),t,o)==n and o.raw[n:]==b"\xaa"*8 and o.raw[n-1]==0
    return o.raw[:n-1]
def clean(o): return {k:clean(v) for k,v in o.items() if v is not Self} if isinstance(o,dict) else [clean(x) for x in o if x is not Self] if isinstance(o,list) else o
R=random.Random(7); n=0
def make(d=0):
    t=R.randrange(9 if d<4 else 5)
    if t==0: return R.choice([0,1,5,0xd,2**32-1,2**63,2**64-1,R.randrange(2**40)])
    if t==1: return R.random()<.5
    if t==2: return R.choice(["","a","Built-In","<a&b>","iç","IOHIDEventDriver"*4])
    if t==3: return bytes(R.randrange(256) for _ in range(R.randrange(9)))
    if t==4: return "x"*R.randrange(5)
    if t<8: return {("k%d"%R.randrange(12)):(Self if R.random()<.08 else make(d+1)) for _ in range(R.randrange(6))}
    return [make(d+1) for _ in range(R.randrange(5))]
for i in range(4000):
    o={"root":make(),"s":make(1)}; b=ser(o); x=conv(b); assert x is not None,o
    assert plistlib.loads(b'<plist version="1.0">'+x+b"</plist>",fmt=plistlib.FMT_XML)==clean(o),(o,x); n+=1
b=ser({"DeviceUsagePairs":[{"DeviceUsage":4,"DeviceUsagePage":13}],"PrimaryUsage":4,"HIDServiceSupport":True}); print(conv(b).decode())
for i in range(4000):                             # damaged: refused or read, never outside the buffer (its end is at an unmapped page)
    c=bytearray(b[:R.randrange(0,len(b)+1)&~3]); 
    for _ in range(R.randrange(3)):
        if c: c[R.randrange(len(c))]=R.randrange(256)
    import mmap; m=mmap.mmap(-1,8192); a=ctypes.addressof(ctypes.c_char.from_buffer(m)); ctypes.CDLL(None).mprotect(ctypes.c_void_p(a+4096),4096,0)
    ctypes.memmove(a+4096-len(c),bytes(c),len(c)); t=(ctypes.c_uint32*(len(c)//4+1))(); L.a7_test(ctypes.c_void_p(a+4096-len(c)),len(c),t,None); n+=1
print("props:",n,"checks ok")
