# Format-argument cross-check between Java `Component.translatable(...)` calls and lang files.
# For every call whose first argument is a string literal key, count the extra arguments and
# compare with the number of printf placeholders (%s/%d/%1$s ...) in zh_cn / en_us.
import io, json, os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
JAVA = os.path.join(ROOT, 'src', 'main', 'java')
LANG = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'mineralindustry', 'lang')
PLACEHOLDER = re.compile(r'%(?:\d+\$)?[sdf]')


def split_call_args(text, start):
    """text[start] is the '(' of translatable; return (args, end_index)."""
    depth = 0
    args = []
    cur = []
    i = start
    in_str = False
    while i < len(text):
        ch = text[i]
        if in_str:
            cur.append(ch)
            if ch == '\\' and i + 1 < len(text):
                cur.append(text[i + 1])
                i += 2
                continue
            if ch == '"':
                in_str = False
            i += 1
            continue
        if ch == '"':
            in_str = True
            cur.append(ch)
        elif ch in '([{':
            depth += 1
            if depth == 1:
                i += 1
                continue
            cur.append(ch)
        elif ch in ')]}':
            depth -= 1
            if depth == 0:
                args.append(''.join(cur).strip())
                return args, i
            cur.append(ch)
        elif ch == ',' and depth == 1:
            args.append(''.join(cur).strip())
            cur = []
        else:
            cur.append(ch)
        i += 1
    return args, i


def iter_java():
    for base, _, files in os.walk(JAVA):
        for f in files:
            if f.endswith('.java'):
                p = os.path.join(base, f)
                yield f, io.open(p, encoding='utf-8', errors='replace').read()


def main():
    zh = json.load(io.open(os.path.join(LANG, 'zh_cn.json'), encoding='utf-8'))
    en = json.load(io.open(os.path.join(LANG, 'en_us.json'), encoding='utf-8'))
    problems = []
    checked = 0
    for fname, text in iter_java():
        for m in re.finditer(r'translatable\(\s*"((?:[^"\\]|\\.)+)"', text):
            key = m.group(1)
            if not key.startswith('mineralindustry.'):
                continue
            if key.endswith('.'):
                continue  # dynamic prefix: "mineralindustry.message." + key
            # locate the '(' directly after the matched `translatable` token
            open_idx = text.index('(', m.start())
            # skip static helper calls like KEY_FOUND (handled below); only literal-first calls
            args, _ = split_call_args(text, open_idx)
            n_args = len(args) - 1
            checked += 1
            for lang_name, d in (('zh_cn', zh), ('en_us', en)):
                if key not in d:
                    problems.append('%s: %s missing in %s' % (fname, key, lang_name))
                    continue
                n_ph = len(PLACEHOLDER.findall(d[key]))
                if n_ph != n_args:
                    problems.append('%s: %s -> %d args in call, %d placeholders in %s (%r)' % (fname, key, n_args, n_ph, lang_name, d[key]))
    # Calls via constants: ProspectorItem KEY_* usages
    const_args = {
        'mineralindustry.message.prospector_none': 1,
        'mineralindustry.message.prospector_found': 6,
        'mineralindustry.message.prospector_near': 0,
        'mineralindustry.message.prospector_cooldown': 0,
    }
    for key, n_args in const_args.items():
        for lang_name, d in (('zh_cn', zh), ('en_us', en)):
            n_ph = len(PLACEHOLDER.findall(d.get(key, '')))
            if n_ph != n_args:
                problems.append('const %s -> %d args in call, %d placeholders in %s' % (key, n_args, n_ph, lang_name))
    print('translatable literal calls checked: %d' % checked)
    if problems:
        for p in problems:
            print('PROBLEM:', p)
        print('FORMAT PROBLEMS: %d' % len(problems))
        return 1
    print('FORMAT ARGS: OK (0 problems)')
    return 0


if __name__ == '__main__':
    sys.exit(main())
