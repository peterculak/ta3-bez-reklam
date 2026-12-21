#!/usr/bin/env python3
"""The gap between the YouTube app and ours, measured on the phone.

  gap.py run [flow ...]        runs the flows of flows.txt (all without names) in both apps, then compares
  gap.py compare RUN_DIR       compares an earlier run again (after editing words.tsv or accepted.txt)
  gap.py list                  the flows

Each flow is written twice in flows.txt, once for YouTube ("name yt | steps") and once for ours ("name ours | steps").
A step ours can't do is a missing flow. Every `snap` is compared with the other app's snap of the same name:
features (YouTube's buttons and labels, through words.tsv), colours, gradients, text sizes, weights and places, and with
`snap NAME feed` also the videos listed. Every `rec`/`endrec` pair is compared as motion. accepted.txt silences findings.
Results: ~/.cache/ta3-ytgap/<time>/report.html and report.txt.
"""
import difflib, fnmatch, html, json, os, re, shlex, subprocess, sys, time, unicodedata
from pathlib import Path

import numpy as np
from PIL import Image

D = Path(__file__).resolve().parent
ROOT = Path.home() / '.cache/ta3-ytgap'
PKG = {'yt': 'com.google.android.youtube', 'ours': 'com.ta3.downloader'}
SIDES = ('yt', 'ours')

# ─── the phone ────────────────────────────────────────────────────────────────

def serial():
    s = os.environ.get('ANDROID_SERIAL')
    if s: return s
    for line in subprocess.run(['adb', 'devices'], capture_output=True, text=True).stdout.splitlines()[1:]:
        p = line.split()
        if len(p) == 2 and p[1] == 'device' and not p[0].startswith('emulator') and '_adb-tls' not in p[0]: return p[0]
    sys.exit('No phone connected')

SERIAL = None

def adb(*a, out=False, check=False):
    r = subprocess.run(['adb', '-s', SERIAL, *a], capture_output=True)
    if check and r.returncode: raise RuntimeError(r.stderr.decode(errors='replace'))
    return r.stdout if out else r.returncode

def sh(cmd): return adb('shell', cmd, out=True).decode(errors='replace')

def px_per_dp(): return int(re.search(r'(\d+)\s*$', sh('wm density').strip()).group(1)) / 160

NODE = re.compile(r'<node ([^>]*?)/?>')
ATTR = re.compile(r'([\w-]+)="([^"]*)"')

def read_screen():
    """The screen's labelled things: [{text, clickable, box}]. None when the phone can't read it (a video playing)."""
    for _ in range(3):
        sh('rm -f /sdcard/gap.xml; uiautomator dump /sdcard/gap.xml >/dev/null 2>&1')
        x = adb('exec-out', 'cat /sdcard/gap.xml', out=True).decode(errors='replace')
        if '<hierarchy' in x: break
    else:
        return None
    nodes = []
    for m in NODE.finditer(x):
        a = dict(ATTR.findall(m.group(1)))
        b = list(map(int, re.findall(r'\d+', a.get('bounds', '')))) or [0, 0, 0, 0]
        for t in (a.get('text', ''), a.get('content-desc', '')):
            t = html.unescape(t).strip()
            if t: nodes.append({'text': t, 'clickable': a.get('clickable') == 'true', 'box': b, 'pkg': a.get('package', '')})
    return nodes

OCR_BIN = ROOT / 'ocr'

def ocr(png):
    if not OCR_BIN.exists() or OCR_BIN.stat().st_mtime < (D / 'ocr.swift').stat().st_mtime:
        ROOT.mkdir(parents=True, exist_ok=True)
        subprocess.run(['swiftc', '-O', str(D / 'ocr.swift'), '-o', str(OCR_BIN)], check=True)
    lines = []
    for l in subprocess.run([str(OCR_BIN), str(png)], capture_output=True, text=True).stdout.splitlines():
        p = l.split('\t', 5)
        if len(p) == 6: lines.append({'box': list(map(int, p[:4])), 'conf': float(p[4]), 'text': p[5]})
    return lines

def fold(s):
    s = unicodedata.normalize('NFKD', s.casefold())
    return re.sub(r'\s+', ' ', ''.join(c for c in s if not unicodedata.combining(c))).strip(' .…')

# ─── running the steps ────────────────────────────────────────────────────────

class Off(Exception):
    """A step that can't be done here: in ours that is a missing flow."""

class Runner:
    def __init__(self, side, out):
        self.side, self.out, self.rec = side, out, None
        self.log = []

    def find(self, text, where=None):
        want = fold(text)
        nodes = [n for n in read_screen() or [] if not where or zone(n['box']) == where]
        for exact in (True, False):
            for n in nodes:
                f = fold(n['text'])
                if (f == want) if exact else want in f:
                    b = n['box']; return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
        tmp = self.out / f'_find.{self.side}.png'
        tmp.write_bytes(adb('exec-out', 'screencap -p', out=True))
        for exact in (True, False):
            for l in ocr(tmp):
                if where and zone(l['box']) != where: continue
                f = fold(l['text'])
                if (f == want) if exact else want in f:
                    b = l['box']; return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
        return None

    def step(self, words):
        cmd, args = words[0], words[1:]
        if cmd == 'start':
            sh(f'am force-stop {PKG[self.side]}')
            sh(f'monkey -p {PKG[self.side]} -c android.intent.category.LAUNCHER 1')
            time.sleep(float(args[0]) if args else 5)
        elif cmd == 'tap':
            at = self.find(args[0], args[1] if len(args) > 1 else None)
            if not at: raise Off(f"no '{args[0]}' to tap" + (f" in the {args[1]} part" if len(args) > 1 else ''))
            sh(f'input tap {at[0]} {at[1]}')
        elif cmd == 'tapre':   # the highest recognised line matching, under y
            tmp = self.out / f'_find.{self.side}.png'
            low = int(args[1]) if len(args) > 1 else 0
            for i in range(5):   # the list may still be loading, or an advert may be first: on down the list
                tmp.write_bytes(adb('exec-out', 'screencap -p', out=True))
                ad = ads({'nodes': read_screen()})
                hits = sorted((l for l in ocr(tmp) if low <= l['box'][1] < 2150 and not inside(l['box'], ad) and re.search(args[0], l['text'], re.I)), key=lambda l: l['box'][1])
                if hits: break
                if i: sh('input swipe 540 1700 540 1100 400')
                time.sleep(1.5)
            if not hits: raise Off(f"nothing like /{args[0]}/ to tap")
            b = hits[0]['box']; sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}')
        elif cmd == 'xy': sh(f'input tap {args[0]} {args[1]}')
        elif cmd == 'swipe':
            way = {'up': (540, 1700, 540, 700), 'down': (540, 700, 540, 1700), 'left': (900, 1200, 150, 1200), 'right': (150, 1200, 900, 1200)}[args[0]]
            if len(args) > 1:   # at a height: a row that scrolls sideways
                y = int(args[1]); way = (way[0], y if args[0] in ('left', 'right') else way[1], way[2], y if args[0] in ('left', 'right') else way[3])
            sh('input swipe %d %d %d %d %s' % (*way, args[2] if len(args) > 2 else 400))
        elif cmd == 'back': sh('input keyevent 4')
        elif cmd == 'skipads':   # YouTube's adverts before a video: skip them when it allows, else wait them out
            end = time.time() + (float(args[0]) if args else 60)
            while time.time() < end:
                nodes = read_screen() or []
                skip = next((n for n in nodes if re.match(r'Skip( ad)?$', n['text'], re.I)), None)
                if skip: b = skip['box']; sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(1.5); continue
                if not any(re.match(r'Sponsored|Ad ·|Visit advertiser', n['text']) and n['box'][1] < 1300 for n in nodes): break
                time.sleep(1)
        elif cmd == 'wait': time.sleep(float(args[0]))
        elif cmd == 'expect':
            if not self.find(args[0]): raise Off(f"'{args[0]}' isn't on the screen")
        elif cmd == 'snap':
            base = self.out / f'{args[0]}.{self.side}'
            png = base.with_suffix(base.suffix + '.png')
            png.write_bytes(adb('exec-out', 'screencap -p', out=True))
            nodes = read_screen()
            json.dump({'nodes': nodes, 'ocr': ocr(png), 'feed': 'feed' in args[1:]}, open(f'{base}.json', 'w'), ensure_ascii=False)
        elif cmd == 'rec':
            sh('rm -f /sdcard/gap.mp4')
            self.rec = (args[0], subprocess.Popen(['adb', '-s', SERIAL, 'shell', 'screenrecord', '--size', '540x1200', '--bit-rate', '12000000', '/sdcard/gap.mp4']))
            time.sleep(1.2)
        elif cmd == 'endrec':
            time.sleep(float(args[0]) if args else 1.5)
            name, p = self.rec
            sh('pkill -INT screenrecord'); p.wait(timeout=20); time.sleep(1)
            adb('pull', '/sdcard/gap.mp4', str(self.out / f'{name}.{self.side}.mp4'))
            self.rec = None
        else:
            raise SystemExit(f'Unknown step: {cmd}')

    def run(self, flow, steps):
        """Returns None when every step was done, or which step couldn't be."""
        for raw in split_steps(steps):
            words = shlex.split(raw)
            if not words: continue
            try:
                self.step(words)
                self.log.append(f'{flow} {self.side}: {raw}')
            except Off as e:
                if self.rec: sh('pkill -INT screenrecord'); self.rec[1].wait(timeout=20); self.rec = None
                return f'{raw}: {e}'
        return None

def split_steps(s):
    out, cur, q = [], '', None
    for c in s:
        if q: q = None if c == q else q
        elif c in '\'"': q = c
        elif c == ';': out.append(cur.strip()); cur = ''; continue
        cur += c
    return out + [cur.strip()]

def flows():
    fl = {}
    for line in open(D / 'flows.txt'):
        if not line.strip() or line.lstrip().startswith('#'): continue
        head, steps = line.split('|', 1)
        name, side = head.split()
        fl.setdefault(name, {})[side] = steps.strip()
    return fl

# ─── comparing ────────────────────────────────────────────────────────────────

def word(W, f):
    """The entry for a label: exact, else a pattern such as '* has new content'."""
    if f in W: return True, W[f]
    for k, v in W.items():
        if '*' in k and fnmatch.fnmatchcase(f, k): return True, v
    return False, None

def words_map():
    m = {}
    for line in open(D / 'words.tsv'):
        if not line.strip() or line.startswith('#'): continue
        p = line.rstrip('\n').split('\t')
        m[fold(p[0])] = [a.strip() for a in p[1].split('|')] if len(p) > 1 and p[1].strip() not in ('', '-') else None
    return m

def accepted():
    acc = []
    for line in open(D / 'accepted.txt'):
        if line.strip() and not line.startswith('#'):
            k, _, why = line.partition('|'); acc.append((k.strip(), why.strip()))
    return acc

def ads(snap):
    """Where the adverts are: ours never has them, so nothing in them counts."""
    return [x['box'] for x in (snap['nodes'] or []) if x['text'].startswith('Sponsored')]

def inside(b, boxes): return any(a[0] <= (b[0] + b[2]) / 2 <= a[2] and a[1] <= (b[1] + b[3]) / 2 <= a[3] for a in boxes)

def on_plain(img, box):
    """Whether a text stands on a plain surface (a label) rather than in a picture (a caption burnt into a thumbnail)."""
    a = np.asarray(img.convert('RGB')).astype(int)
    x0, y0, x1, y1 = box; H, W_ = a.shape[:2]
    ring = np.concatenate([a[max(y0 - 6, 0), max(x0, 0):min(x1, W_)], a[min(y1 + 5, H - 1), max(x0, 0):min(x1, W_)],
                           a[max(y0, 0):min(y1, H), max(x0 - 6, 0)], a[max(y0, 0):min(y1, H), min(x1 + 5, W_ - 1)]])
    return len(ring) > 0 and float(np.abs(ring - np.median(ring, 0)).sum(1).mean()) < 18

def masked(img, snap):
    """The screenshot with the adverts painted over in one colour the palette leaves out."""
    m = img.convert('RGB').copy()
    from PIL import ImageDraw
    for b in ads(snap): ImageDraw.Draw(m).rectangle(b, fill=MASK)
    return m

MASK = (252, 0, 252)

def labels(snap, img):
    """What a screen says outside adverts: its labels (the phone's reading, else none) and the recognised lines on plain ground."""
    ad = ads(snap)
    n = [x for x in (snap['nodes'] or []) if x['pkg'] != 'com.android.systemui' and not inside(x['box'], ad)]
    return n, [l for l in snap['ocr'] if l['box'][1] > 120 and not inside(l['box'], ad) and on_plain(img, l['box'])]

def zone(box, H=2400):
    """Header, bottom bar or the list between: a label must be found in the same part of the screen."""
    y = (box[1] + box[3]) / 2
    return 'top' if y < 0.18 * H else 'bottom' if y > 0.9 * H else 'middle'

def letter_height(img, box):
    """The height of the letters' body, without accents and tails: rows holding at least 30 % of the busiest row's ink."""
    a = np.asarray(img.convert('L').crop(tuple(box))).astype(int)
    if a.size == 0: return 0
    ink = np.abs(a - np.median(a)) > 60
    rows = ink.sum(1)
    return int((rows >= 0.3 * rows.max()).sum()) if rows.max() else 0

CONTENT = re.compile(r' – | - |\d{1,2}:\d{2}|views|ago|zhliadnut|pred \d')

def lab(rgb):
    c = np.asarray(rgb, float) / 255
    c = np.where(c > 0.04045, ((c + 0.055) / 1.055) ** 2.4, c / 12.92)
    xyz = c @ np.array([[0.4124, 0.2126, 0.0193], [0.3576, 0.7152, 0.1192], [0.1805, 0.0722, 0.9505]])
    xyz /= [0.9505, 1, 1.089]
    f = np.where(xyz > 0.008856, np.cbrt(xyz), 7.787 * xyz + 16 / 116)
    return np.stack([116 * f[..., 1] - 16, 500 * (f[..., 0] - f[..., 1]), 200 * (f[..., 1] - f[..., 2])], -1)

def hexc(c): return '#%02X%02X%02X' % tuple(int(v) for v in c)

def flat_palette(img):
    """The colours of plain surfaces (backgrounds, chips, bars), with how much of the screen and where. Pictures don't count."""
    a = np.asarray(img.convert('RGB'))[128:].astype(int)   # not the status bar
    s = a[::3, ::3]
    q = (s // 4) * 4
    same = np.ones(q.shape[:2], bool)
    for dy, dx in ((0, 1), (1, 0), (0, 2), (2, 0)):
        same[:-dy or None, :-dx or None] &= (np.abs(q[dy:, dx:] - q[:-dy or None, :-dx or None]).sum(-1) == 0)
    keys = q[same].reshape(-1, 3)
    ys = np.nonzero(same)[0] * 3 + 128
    if not len(keys): return []
    k1 = keys[:, 0] * 65536 + keys[:, 1] * 256 + keys[:, 2]
    uniq, inv, cnt = np.unique(k1, return_inverse=True, return_counts=True)
    total = same.size
    out = []
    for i in np.argsort(-cnt)[:12]:
        if cnt[i] / total < 0.004: break
        c = [uniq[i] // 65536, uniq[i] // 256 % 256, uniq[i] % 256]
        if c == list(MASK): continue
        y = ys[inv == i]
        out.append({'colour': c, 'share': float(cnt[i] / total), 'from': int(np.percentile(y, 5)), 'to': int(np.percentile(y, 95))})
    return out

def column_profile(img):
    """The background's colour down the screen, row by row: the median of each row's plain pixels."""
    a = np.asarray(img.convert('RGB')).astype(int)
    h = a.shape[0]
    prof = []
    for y in range(0, h, 8):
        row = a[y, ::4]
        d = np.abs(np.diff(row, axis=0)).sum(-1)
        plain = row[1:][d < 6]
        prof.append(np.median(plain, 0) if len(plain) > len(row) * 0.85 else None)
    return prof

def gradients(img):
    """Stretches where the plain background changes colour smoothly, top to bottom: (from y, to y, colour at each end)."""
    prof = column_profile(img)
    out, start = [], None
    for i in range(1, len(prof)):
        a, b = prof[i - 1], prof[i]
        smooth = a is not None and b is not None and 0 < float(np.abs(lab(a) - lab(b)).sum()) < 4
        if smooth and start is None: start = i - 1
        if not smooth and start is not None:
            if i - start >= 6 and float(np.abs(lab(prof[start]) - lab(prof[i - 1])).sum()) > 6:
                out.append({'from': start * 8, 'to': (i - 1) * 8, 'top': hexc(prof[start]), 'bottom': hexc(prof[i - 1])})
            start = None
    return out

def ink(img, box):
    """A text's colour and how heavy it is: the share of the box its letters cover."""
    x0, y0, x1, y1 = box
    a = np.asarray(img.convert('RGB').crop((x0, y0, max(x1, x0 + 1), max(y1, y0 + 1)))).reshape(-1, 3).astype(int)
    if not len(a): return None, 0
    ground = np.median(a, 0)
    far = np.abs(a - ground).sum(1) > 120
    if not far.any(): return None, 0
    return hexc(np.median(a[far], 0)), float(far.mean())

def compare_snap(name, yt, ours, imgs, dp, W):
    found = []
    def add(kind, key, what, **more): found.append({'kind': kind, 'id': f'{kind}:{name}:{key}', 'screen': name, 'what': what, **more})

    yi, oi = imgs
    ynodes, yocr = labels(yt, yi)
    onodes, oocr = labels(ours, oi)
    ours_words = [(fold(x['text']), zone(x['box'])) for x in onodes] + [(fold(l['text']), zone(l['box'])) for l in oocr]
    def has(word, where):
        f = fold(word)
        return any((f == w or (len(f) > 3 and f in w)) and z == where for w, z in ours_words)

    # features: YouTube's buttons and labels, in our words
    seen = set()
    for t, b in [(x['text'], x['box']) for x in ynodes] + [(l['text'], l['box']) for l in yocr if fold(l['text']) in W]:
        f = fold(t)
        if f in seen or not f: continue
        seen.add(f)
        known, ours_name = word(W, f)
        if known:
            if ours_name is None: continue
            if not any(has(w, zone(b)) for w in ours_name): add('feature', t, f"YouTube has “{t}”, ours has no “{' / '.join(ours_name)}”", label=t)
        elif any(f == w for w, _ in ours_words): continue   # a name both show
        elif len(t) <= 40 and not CONTENT.search(t) and not t.startswith('Sponsored'):
            add('unknown', t, f"YouTube's label “{t}” isn't in words.tsv: add what ours calls it, or '-' if it doesn't matter")

    # colours of plain surfaces
    yi, oi = masked(yi, yt), masked(oi, ours)
    op = flat_palette(oi)
    for c in flat_palette(yi):
        if c['share'] < 0.01: continue
        near = min(op, key=lambda o: float(np.linalg.norm(lab(o['colour']) - lab(c['colour']))), default=None)
        de = float(np.linalg.norm(lab(near['colour']) - lab(c['colour']))) if near else 99
        if de > 3.5:
            add('colour', hexc(c['colour']), f"YouTube's surface {hexc(c['colour'])} ({c['share']:.0%} of the screen, y {c['from']}–{c['to']}) "
                f"has no match in ours; nearest {hexc(near['colour']) if near else '—'} (ΔE {de:.1f})", y=c['from'])

    # gradients
    og = gradients(oi)
    for g in gradients(yi):
        if not any(o['from'] < g['to'] and g['from'] < o['to'] for o in og):
            add('gradient', f"{g['from']}", f"YouTube's background has a gradient between y {g['from']} and {g['to']}; ours is plain there", y=g['from'])
    for g in og:
        if not any(o['from'] < g['to'] and g['from'] < o['to'] for o in gradients(yi)):
            add('gradient', f"ours-{g['from']}", f"Ours has a gradient at y {g['from']}–{g['to']} that YouTube hasn't", y=g['from'])

    # texts on both: size, weight, colour, place
    pairs = []
    for l in yocr:
        f = fold(l['text'])
        cands = [f] + (W.get(f) or [])
        for o in oocr:
            if fold(o['text']) in [fold(c) for c in cands]:
                pairs.append((l, o)); break
        else:
            if len(f) > 12:   # a title: the closest one
                best = max(oocr, key=lambda o: difflib.SequenceMatcher(None, f, fold(o['text'])).ratio(), default=None)
                if best and difflib.SequenceMatcher(None, f, fold(best['text'])).ratio() > 0.85: pairs.append((l, best))
    for l, o in pairs:
        hy, ho = letter_height(yi, l['box']) / dp, letter_height(oi, o['box']) / dp
        if not hy or not ho: continue
        key = l['text'][:30]
        if abs(hy - ho) > 1.5 and abs(hy - ho) / hy > 0.08:
            add('font', key, f"“{l['text'][:40]}”: letters {hy:.1f} dp high in YouTube, {ho:.1f} dp in ours", y=l['box'][1])
        cy, wy = ink(yi, l['box']); co, wo = ink(oi, o['box'])
        if wy and wo and abs(wy - wo) / max(wy, wo) > 0.3:
            add('weight', key, f"“{l['text'][:40]}”: {'bolder' if wy > wo else 'lighter'} in YouTube (ink {wy:.0%} vs {wo:.0%})", y=l['box'][1])
        if cy and co and float(np.linalg.norm(lab(list(bytes.fromhex(cy[1:]))) - lab(list(bytes.fromhex(co[1:]))))) > 8:
            add('textcolour', key, f"“{l['text'][:40]}”: {cy} in YouTube, {co} in ours", y=l['box'][1])
        dx, dy = (o['box'][0] - l['box'][0]) / dp, (o['box'][1] - l['box'][1]) / dp
        if fold(l['text']) == fold(o['text']) or len(fold(l['text'])) < 13:
            if abs(dx) > 4 or abs(dy) > 4:
                add('place', key, f"“{l['text'][:40]}”: ours is {dx:+.0f} dp across, {dy:+.0f} dp down from YouTube's", y=l['box'][1])

    # the videos listed
    if yt.get('feed'):
        titles = lambda ls: [fold(x['text']) for x in ls if len(fold(x['text'])) > 14 and not CONTENT.search(x['text']) and zone(x['box']) == 'middle']
        ty, to = titles(yocr), titles(oocr)
        missing = [t for t in ty if not any(difflib.SequenceMatcher(None, t, o).ratio() > 0.8 or t in o or o in t for o in to)]
        if ty and missing:
            add('feed', 'videos', f"{len(ty) - len(missing)} of {len(ty)} texts on YouTube's screen are also on ours. Not on ours: " + '; '.join(f'“{m[:50]}”' for m in missing[:8]))
    return found

def motion(mp4):
    """How the screen changes: the share of the way from the first frame to the last, frame by frame, with times."""
    t = [float(x) for x in subprocess.run(['ffprobe', '-v', 'error', '-select_streams', 'v', '-show_entries', 'packet=pts_time', '-of', 'csv=p=0', str(mp4)],
                                          capture_output=True, text=True).stdout.replace(',', '').split()]
    t.sort()
    raw = subprocess.run(['ffmpeg', '-v', 'error', '-i', str(mp4), '-fps_mode', 'passthrough', '-vf', 'scale=54:120,format=gray', '-f', 'rawvideo', '-'], capture_output=True).stdout
    n = 54 * 120
    f = np.frombuffer(raw, np.uint8)[: len(raw) // n * n].reshape(-1, n).astype(float)
    if len(f) < 3: return None
    t = t[: len(f)] if len(t) >= len(f) else list(np.arange(len(f)) / 60)
    step = np.abs(np.diff(f, axis=0)).mean(1)
    moving = np.nonzero(step > 1.2)[0]
    if not len(moving): return {'ms': 0, 'curve': []}
    a, b = moving[0], moving[-1] + 1
    span = f[b] - f[a]
    denom = (span * span).sum() or 1
    curve = [float(((f[i] - f[a]) * span).sum() / denom) for i in range(a, b + 1)]
    ts = [t[i] - t[a] for i in range(a, b + 1)]
    return {'ms': round((t[b] - t[a]) * 1000), 'curve': curve, 'times': ts, 'from': t[a], 'to': t[b]}

def at(curve, times, x):
    """The curve's way at x (0..1 of its duration)."""
    if not curve: return 0
    T = times[-1] or 1
    return float(np.interp(x * T, times, curve))

def compare_motion(name, my, mo):
    found = []
    if not my or not mo: return found
    if mo['ms'] == 0 and my['ms']:
        return [{'kind': 'motion', 'id': f'motion:{name}:none', 'screen': name, 'what': f'YouTube moves for {my["ms"]} ms here, ours changes in one frame or not at all'}]
    if abs(my['ms'] - mo['ms']) > max(40, 0.2 * my['ms']):
        found.append({'kind': 'motion', 'id': f'motion:{name}:duration', 'screen': name, 'what': f'Takes {my["ms"]} ms in YouTube, {mo["ms"]} ms in ours'})
    xs = np.linspace(0, 1, 11)
    cy = [at(my['curve'], my['times'], x) for x in xs]; co = [at(mo['curve'], mo['times'], x) for x in xs]
    rms = float(np.sqrt(np.mean((np.array(cy) - np.array(co)) ** 2)))
    if rms > 0.12:
        found.append({'kind': 'motion', 'id': f'motion:{name}:curve', 'screen': name,
                      'what': f'Moves differently (difference {rms:.2f}): way at each tenth, YouTube ' + ' '.join(f'{v:.2f}' for v in cy) + ' / ours ' + ' '.join(f'{v:.2f}' for v in co)})
    if max(my['curve']) > 1.25 and max(mo['curve']) <= 1.1:
        found.append({'kind': 'motion', 'id': f'motion:{name}:overshoot', 'screen': name, 'what': 'YouTube goes past the end and springs back; ours stops'})
    return found

def strip(mp4, m, out_png, n=8):
    """n frames across the movement, side by side."""
    if not m or not m.get('curve'): return False
    frames = []
    for i in range(n):
        ts = m['from'] + (m['to'] - m['from']) * i / (n - 1)
        r = subprocess.run(['ffmpeg', '-v', 'error', '-ss', f'{ts:.3f}', '-i', str(mp4), '-frames:v', '1', '-vf', 'scale=135:300', '-f', 'image2pipe', '-vcodec', 'png', '-'], capture_output=True)
        if r.stdout:
            import io; frames.append(Image.open(io.BytesIO(r.stdout)).convert('RGB'))
    if not frames: return False
    s = Image.new('RGB', (135 * len(frames) + 4 * (len(frames) - 1), 300), (40, 40, 40))
    for i, fr in enumerate(frames): s.paste(fr, (i * 139, 0))
    s.save(out_png); return True

KINDS = [('flow', 'Missing flows'), ('feature', 'Missing features'), ('feed', 'Different videos'), ('motion', 'Motion'), ('glow', 'Glow behaviour'),
         ('colour', 'Colours'), ('gradient', 'Gradients'), ('font', 'Text sizes'), ('weight', 'Text weight'),
         ('textcolour', 'Text colours'), ('place', 'Places'), ('unknown', 'Labels to classify (words.tsv)')]

def compare(run):
    run = Path(run)
    dp = json.load(open(run / 'phone.json'))['dp']
    W, acc = words_map(), accepted()
    found = json.load(open(run / 'flows.json'))   # missing flows found while running
    screens = sorted({p.name.split('.')[0] for p in run.glob('*.yt.json')})
    for s in screens:
        if not (run / f'{s}.ours.json').exists():
            continue
        found += compare_snap(s, json.load(open(run / f'{s}.yt.json')), json.load(open(run / f'{s}.ours.json')),
                              (Image.open(run / f'{s}.yt.png'), Image.open(run / f'{s}.ours.png')), dp, W)
    moves = sorted({p.name.split('.')[0] for p in run.glob('*.yt.mp4')})
    import glow
    for m in moves:
        if not (run / f'{m}.ours.mp4').exists(): continue
        if m.startswith('glow'):
            per_row = 2400 / glow.H / dp
            gy, go = glow.analyse(run / f'{m}.yt.mp4', per_row), glow.analyse(run / f'{m}.ours.mp4', per_row)
            json.dump({'yt': gy, 'ours': go}, open(run / f'{m}.glow.json', 'w'), default=str)
            print(f'{m}: YouTube {gy}\n{m}: ours    {go}')
            found += glow.compare(m, gy, go)
            continue
        my, mo = motion(run / f'{m}.yt.mp4'), motion(run / f'{m}.ours.mp4')
        strip(run / f'{m}.yt.mp4', my, run / f'{m}.yt.strip.png'); strip(run / f'{m}.ours.mp4', mo, run / f'{m}.ours.strip.png')
        found += compare_motion(m, my, mo)
    open_, silenced = [], []
    for f in found:
        why = next((w for k, w in acc if fnmatch.fnmatchcase(f['id'], k)), None)
        (silenced if why is not None else open_).append({**f, 'accepted': why})
    report(run, open_, silenced, screens, moves)
    return open_

def report(run, open_, silenced, screens, moves):
    merged, at = [], {}
    for f in open_:
        if f['kind'] in ('feature', 'unknown'):
            k = (f['kind'], f['what'])
            if k in at: at[k]['screen'] += ', ' + f['screen']; at[k]['id'] += ' ' + f['id']; continue
            at[k] = f = dict(f)
        merged.append(f)
    open_ = merged
    txt = []
    for k, title in KINDS:
        fs = [f for f in open_ if f['kind'] == k]
        if fs:
            txt.append(f'\n## {title} ({len(fs)})')
            txt += [f"- [{f['screen']}] {f['what']}\n    id: {f['id']}" for f in fs]
    txt.append(f'\n{len(open_)} open, {len(silenced)} accepted (accepted.txt). Pictures: {run / "report.html"}')
    (run / 'report.txt').write_text('\n'.join(txt))
    print('\n'.join(txt))
    e = html.escape
    h = ['<!DOCTYPE html><meta charset=utf-8><title>YouTube gap</title><style>body{background:#111;color:#eee;font:15px system-ui;margin:24px}'
         'img{width:300px;border:1px solid #333}.pair{display:flex;gap:16px;align-items:flex-start;margin:12px 0 32px}'
         'li{margin:4px 0}code{color:#999;font-size:12px}h2{margin-top:32px}.strip img{width:auto;max-width:100%}</style>',
         f'<h1>YouTube gap</h1><p>{len(open_)} open, {len(silenced)} accepted</p>']
    for k, title in KINDS:
        fs = [f for f in open_ if f['kind'] == k]
        if fs: h.append(f'<h2>{e(title)} ({len(fs)})</h2><ul>' + ''.join(f"<li>[{e(f['screen'])}] {e(f['what'])}<br><code>{e(f['id'])}</code></li>" for f in fs) + '</ul>')
    h.append('<h2>Screens</h2>')
    for s in screens:
        h.append(f'<h3>{e(s)}</h3><div class=pair><div>YouTube<br><img src="{s}.yt.png"></div><div>Ours<br>'
                 + (f'<img src="{s}.ours.png">' if (run / f'{s}.ours.png').exists() else 'not reached') + '</div></div>')
    if moves: h.append('<h2>Motion</h2>')
    for m in moves:
        h.append(f'<h3>{e(m)}</h3><div class=strip>YouTube<br><img src="{m}.yt.strip.png"><br>Ours<br><img src="{m}.ours.strip.png"></div>')
    if silenced:
        h.append('<h2>Accepted</h2><ul>' + ''.join(f"<li>[{e(f['screen'])}] {e(f['what'])} — <i>{e(f['accepted'])}</i></li>" for f in silenced) + '</ul>')
    (run / 'report.html').write_text('\n'.join(h))

def main():
    global SERIAL
    a = sys.argv[1:]
    if not a or a[0] == 'list':
        for n, s in flows().items(): print(n, '(' + ', '.join(s) + ')')
        return
    if a[0] == 'compare':
        sys.exit(1 if compare(a[1]) else 0)
    if a[0] != 'run': sys.exit(__doc__)
    SERIAL = serial()
    if 'mDreamingLockscreen=true' in sh('dumpsys window'): sys.exit('The phone is locked: ask the user to unlock it')
    fl = flows()
    names = a[1:] or list(fl)
    for n in names:
        if n not in fl: sys.exit(f'No flow {n}. There are: {", ".join(fl)}')
    run = ROOT / time.strftime('%Y%m%d-%H%M%S'); run.mkdir(parents=True)
    json.dump({'dp': px_per_dp()}, open(run / 'phone.json', 'w'))
    vol = re.search(r'volume is (\d+)', sh('cmd media_session volume --stream 3 --get'))
    sh('cmd media_session volume --stream 3 --set 0')
    missing = []
    try:
        for n in names:
            for side in SIDES:
                if side not in fl[n]:
                    if side == 'ours': missing.append({'kind': 'flow', 'id': f'flow:{n}', 'screen': n, 'what': 'No steps for ours in flows.txt'})
                    continue
                r = Runner(side, run)
                print(f'{n} {side}…', flush=True)
                fail = r.run(n, fl[n][side])
                sh(f'am force-stop {PKG[side]}')   # else YouTube's picture-in-picture floats over ours
                if fail:
                    print(f'  stopped: {fail}')
                    if side == 'ours': missing.append({'kind': 'flow', 'id': f'flow:{n}', 'screen': n, 'what': f'Ours can\'t: {fail}'})
                    else: print('  (YouTube\'s steps went astray: fix flows.txt)')
    finally:
        sh('cmd media_session dispatch pause')
        if vol: sh(f'cmd media_session volume --stream 3 --set {vol.group(1)}')
        json.dump(missing, open(run / 'flows.json', 'w'))
    sys.exit(1 if compare(run) else 0)

if __name__ == '__main__':
    main()
