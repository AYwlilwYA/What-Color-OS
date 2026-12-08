"""设置项接线审计：每个 Prefs 键在「UI 写入 / hook 消费 / 预览消费」三侧的实际引用数。

判据（静态计数，纯 stdlib）：
  - 键常量在 `config/Prefs.kt` 声明；
  - 全仓按 `Prefs.<常量名>` 引用点计数，按目录分到 hook / ui / other / test；
  - `ui=0` 且 `hook>0` ⇒ hook 读但没人写（死读）；
  - `hook=0` 且 `ui>0` ⇒ 只有 UI 没有 hook 消费（假控件，验收①红线）；
  - 两侧都 0 ⇒ 常量无引用（死键）。

用法：
  python -I scripts/prefs_wiring_audit.py [仓库根目录] [--json]
退出码 0=无「假控件/死键」，1=有。
"""
import io
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
for a in sys.argv[1:]:
    if not a.startswith('--'):
        ROOT = a

MAIN = os.path.join(ROOT, 'app/src/main/kotlin/com/coloros16/liquidglass')
TEST = os.path.join(ROOT, 'app/src/test')


def read(p):
    try:
        return io.open(p, encoding='utf-8').read()
    except Exception:
        return ''


def walk(base, exts=('.kt',)):
    out = []
    for dirpath, _, files in os.walk(base):
        for f in files:
            if f.endswith(exts):
                out.append(os.path.join(dirpath, f))
    return out


def helpers_for(prefs_src, name):
    """Prefs.kt 里引用该键的辅助函数名（fun xxx(...) 体内出现 Prefs.KEY 或裸 KEY_）。"""
    out = []
    for m in re.finditer(r'\n\s*(?:@\w+\s+)?fun\s+(\w+)\s*\(', prefs_src):
        fn = m.group(1)
        start = m.end()
        depth = 1
        i = m.end() - 1
        # 从 '(' 开始配对，找到函数体结尾（粗略：花括号配对）
        j = prefs_src.find('{', start)
        if j < 0:
            continue
        k = j
        d = 0
        while k < len(prefs_src):
            c = prefs_src[k]
            if c == '{':
                d += 1
            elif c == '}':
                d -= 1
                if d == 0:
                    break
            k += 1
        body = prefs_src[j:k + 1]
        if re.search(r'\b' + name + r'\b', body):
            out.append(fn)
    return out


def main():
    prefs_src = read(os.path.join(MAIN, 'config/Prefs.kt'))
    keys = re.findall(r'const val (KEY_\w+|DEFAULT_\w+)\s*=\s*"([^"]+)"', prefs_src)
    consts = [(n, v) for n, v in keys if n.startswith('KEY_')]

    files = [(p, read(p)) for p in walk(MAIN)]
    tests = [(p, read(p)) for p in walk(TEST)]

    def bucket(rel):
        if rel.startswith('hook/'):
            return 'hook'
        if rel.startswith('ui/'):
            return 'ui'
        return 'other'

    rows = []
    for name, value in consts:
        pat = re.compile(r'\bPrefs\.' + name + r'\b')
        hook = ui = other = 0
        helper = 0
        fns = helpers_for(prefs_src, name)
        fn_pats = [re.compile(r'\bPrefs\.' + f + r'\s*\(') for f in fns]
        for p, src in files:
            n = len(pat.findall(src))
            rel = os.path.relpath(p, MAIN).replace('\\', '/')
            if rel == 'config/Prefs.kt':
                # 常量自身的读取辅助：算消费通道，不算 UI 写入
                helper += n
            elif n:
                if bucket(rel) == 'hook':
                    hook += n
                elif bucket(rel) == 'ui':
                    ui += n
                else:
                    other += n
            for fp in fn_pats:
                c = len(fp.findall(src))
                if not c:
                    continue
                if bucket(rel) == 'hook':
                    hook += c
                elif bucket(rel) == 'ui':
                    ui += c
                else:
                    other += c
        tn = sum(len(pat.findall(s)) for _, s in tests)
        rows.append({
            'const': name, 'key': value, 'helpers': fns,
            'hook': hook, 'ui': ui, 'other': other, 'helper': helper, 'test': tn,
        })

    consumed = lambda r: r['hook'] + r['other'] + r['helper']
    fake = [r for r in rows if consumed(r) == 0 and r['ui'] > 0]
    dead = [r for r in rows if consumed(r) == 0 and r['ui'] == 0]
    hook_only = [r for r in rows if r['hook'] > 0 and r['ui'] == 0 and r['other'] == 0]

    if '--json' in sys.argv:
        print(json.dumps({'rows': rows, 'fake': fake, 'dead': dead, 'hookOnly': hook_only},
                         ensure_ascii=False, indent=1))
        return 0 if not fake and not dead else 1

    print(f"keys={len(rows)}")
    print(f"\n== 只有 UI/其他、hook 零消费（假控件嫌疑）: {len(fake)}")
    for r in fake:
        print(f"  {r['const']:<44} {r['key']:<42} ui={r['ui']} other={r['other']} test={r['test']}")
    print(f"\n== 全仓零引用（死键）: {len(dead)}")
    for r in dead:
        print(f"  {r['const']:<44} {r['key']}")
    print(f"\n== hook 读但无 UI 写（默认值驱动）: {len(hook_only)}")
    for r in hook_only:
        print(f"  {r['const']:<44} {r['key']:<42} hook={r['hook']}")
    return 0 if not fake and not dead else 1


if __name__ == '__main__':
    sys.exit(main())
