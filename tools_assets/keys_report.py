# List all Java-scanned translation keys and compare to lang files.
import io, json, os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import scan_java_keys

ROOT = os.path.dirname(HERE)
zh = json.load(io.open(os.path.join(ROOT, 'src/main/resources/assets/mineralindustry/lang/zh_cn.json'), encoding='utf-8'))
en = json.load(io.open(os.path.join(ROOT, 'src/main/resources/assets/mineralindustry/lang/en_us.json'), encoding='utf-8'))
sc = scan_java_keys.scan()
exact = {k: v for k, v in sc.items() if not k.endswith('.')}
print('exact keys: %d, prefixes: %d' % (len(exact), len(sc) - len(exact)))
for k in sorted(exact):
    print('  %-55s | %-28s | %s' % (k, zh.get(k, '<<MISSING>>'), 'zh=en' if k in zh and k in en else ('MISSING-EN' if k in zh else '')))
print('prefixes:')
for k in sorted(sc):
    if k.endswith('.'):
        hits = [x for x in zh if x.startswith(k)]
        print('  %-30s %d keys (%s)' % (k, len(hits), ','.join(sorted(sc[k]))))
