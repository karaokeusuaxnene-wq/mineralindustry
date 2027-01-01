# -*- coding: utf-8 -*-
"""Build a local copy of lead's tools/validate.py with ONLY the crafting-result
namespace lookup fixed, so assets can verify recipe contents without editing
lead's file.  Bug in lead's current validate.py: craft_expected keys are bare
ids ("arc_furnace_base") while result id is "mineralindustry:arc_furnace_base".
"""
import io, os
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
src = io.open(os.path.join(ROOT, 'tools', 'validate.py'), encoding='utf-8').read()
a = ('        if rid not in craft_expected:\n'
     '            warn("未预期的合成表产物 %s (%s)" % (rid, f))\n'
     '            continue\n'
     '        exp = craft_expected[rid]')
b = ('        key = rid[len(NS) + 1:] if rid.startswith(NS + ":") else rid\n'
     '        if key not in craft_expected:\n'
     '            warn("未预期的合成表产物 %s (%s)" % (rid, f))\n'
     '            continue\n'
     '        exp = craft_expected[key]')
if a in src:
    src = src.replace(a, b)
    src = src.replace('found_craft[rid] = f', 'found_craft[key] = f')
    print('patched craft key lookup')
elif 'key = rid[len(NS) + 1:]' in src:
    print('already patched')
else:
    raise SystemExit('pattern not found; lead validator changed, re-check manually')
out = os.path.join(HERE, 'lead_validate_sim.py')
io.open(out, 'w', encoding='utf-8', newline='\n').write(src)
print('wrote', out)
