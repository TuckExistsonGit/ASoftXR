#!/usr/bin/env python3
"""raw7c.py CACHE IMAGE FROM TO: like code7c.py, every instruction."""
import sys,re
s=open("/mnt/d/ios7/tools/code7c.py").read()
s=re.sub(r'    if n or x\.mnemonic in.*: print','    print',s)
exec(s)
