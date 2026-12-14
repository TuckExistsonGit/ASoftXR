#!/usr/bin/env python3
"""Writes src/rt_texts.rs from OneiOS's userland/roottweak/tweaks.py: every long string literal of a tweak function, as a constant named
after the function and the literal's place in it (docstrings left out), and the kernel_features table. The port (src/rt_tweaks.rs) takes
the report's and the boot contract's long texts from there, so it cannot differ from the Python source by a typo.
  python3 -I gen-rt-texts.py /path/to/oneios/userland/roottweak/tweaks.py > src/rt_texts.rs
"""
import ast
import sys

src = open(sys.argv[1], encoding='utf-8').read()
tree = ast.parse(src)
inside_f = set()
for n in ast.walk(tree):
    if isinstance(n, ast.JoinedStr):
        for c in ast.walk(n):
            if isinstance(c, ast.Constant):
                inside_f.add(id(c))


def raw(v):
    assert '"#' not in v
    return 'r#"' + v + '"#'


out = ['#![allow(dead_code)]',
       '//! Generated from userland/roottweak/tweaks.py by gen-rt-texts.py: the long texts of the report and the boot contract, as the Python',
       '//! source has them, so that the port cannot differ from them by a typo.', '']
feats = None
for f in tree.body:
    if not isinstance(f, ast.FunctionDef):
        continue
    doc = ast.get_docstring(f, clean=False)
    items = sorted((n.lineno, n.col_offset, n.value) for n in ast.walk(f)
                   if isinstance(n, ast.Constant) and isinstance(n.value, str) and len(n.value) > 50 and id(n) not in inside_f)
    for i, (_, _, v) in enumerate(items):
        if doc is not None and v == doc:
            continue
        out.append(f'pub const {f.name.upper().lstrip("_")}_{i}: &str = {raw(v)};')
    if f.name == 'kernel_features':
        for n in ast.walk(f):
            if isinstance(n, ast.Assign) and getattr(n.targets[0], 'id', None) == 'features':
                feats = ast.literal_eval(n.value)
out.append('')
out.append(f'pub const FEATURES: [(&str, &str, &str); {len(feats)}] = [')
for a, b, c in feats:
    out.append(f'    ({raw(a)}, {raw(b)}, {raw(c)}),')
out.append('];')
print('\n'.join(out))
