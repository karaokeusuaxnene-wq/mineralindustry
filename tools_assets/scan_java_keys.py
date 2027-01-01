# -*- coding: utf-8 -*-
"""Scan Java sources for all translation keys (mineralindustry.* and bare container/message/... keys)."""
import os, re, json, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
JAVA = os.path.join(ROOT, 'src', 'main', 'java')

def scan():
    keys = {}
    for root, d, fs in os.walk(JAVA):
        for f in fs:
            if not f.endswith('.java'):
                continue
            p = os.path.join(root, f)
            t = open(p, encoding='utf-8', errors='replace').read()
            for m in re.finditer(r'Component\.translatable\(\s*"([^"]+)"', t):
                keys.setdefault(m.group(1), set()).add(f)
            for m in re.finditer(r'"(mineralindustry\.[A-Za-z0-9_.]+)"', t):
                keys.setdefault(m.group(1), set()).add(f)
            for m in re.finditer(r'"((?:container|message|tooltip|gui|screen)\.[A-Za-z0-9_.]+)"', t):
                keys.setdefault(m.group(1), set()).add(f)
            for m in re.finditer(r'getKey\(\s*"([^"]+)"', t):
                keys.setdefault(m.group(1), set()).add(f)
    return keys

if __name__ == '__main__':
    keys = scan()
    out = {k: sorted(v) for k, v in sorted(keys.items())}
    print(json.dumps(out, ensure_ascii=False, indent=1))
    print('TOTAL', len(out), file=sys.stderr)
