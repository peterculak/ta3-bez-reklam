"""The Shorts block of the home page (a 2x2 grid of tiles): where it is, and which tiles move.

At the user's font the block is 1733 px tall (rows 862 px, 9 px between), so it is rarely whole on the screen. It is found by
the gap between its two rows (`g` = that gap's first row); the tiles follow from g. Numbers are for 1080x2400 and are scaled by
the image's width / 1080, so a 540x1200 recording's first frame works with the same code."""
import subprocess
import numpy as np

W, H, FPS = 108, 240, 1
ROW, GAP = 862, 9   # a row's height, the rows between the two rows (YouTube's)
# a tile row's height in each app at the user's font, measured 2026-12-21 (ours: rows 1095–1898)
ROWS = {'yt': 862, 'ours': 804}
SEEN = (230, 2190)  # only this part of the screen counts

def runs(mask):
    """[(start, end)] of the consecutive True values."""
    out, start = [], None
    for i, v in enumerate(np.append(mask, False)):
        if v and start is None: start = i
        if not v and start is not None: out.append((start, i)); start = None
    return out

def find_block(img):
    """{'g', 'gap': [x0, x1]} in the image's pixels, or None: 4-14 consecutive rows where the means of x 100-440 and of x 640-980
    are both < 25 (grey), inside a run of the vertical gap (x 530-550) at least 400 px long."""
    a = np.asarray(img.convert('RGB')).astype(int)
    s = a.shape[1] / 1080
    grey = a.mean(-1)
    left = grey[:, int(100 * s):int(440 * s)].mean(1) < 25
    right = grey[:, int(640 * s):int(980 * s)].mean(1) < 25
    row_gap = left & right
    # the vertical gap: rows where the columns at the screen's middle are dark
    mid = a[:, int(538 * s):int(542 * s)].max(-1)   # the gap's centre: it is only 8 px wide
    vert = (mid < 40).all(1)
    for v0, v1 in runs(vert):
        if (v1 - v0) < 400 * s: continue
        for r0, r1 in runs(row_gap[v0:v1]):
            r0, r1 = r0 + v0, r1 + v0
            if r0 == v0 or r1 == v1: continue   # the run's own ends are not a gap between two rows
            if not 4 * s - 0.5 <= r1 - r0 <= 14 * s + 0.5: continue
            # the columns dark through the rows around the gap: the vertical gap's width
            rows = [r for r in range(v0, v1) if not row_gap[r]]
            cols = (a[rows][:, int(500 * s):int(580 * s)].max(-1) < 40).mean(0) > 0.9
            c = [(x0, x1) for x0, x1 in runs(cols) if 4 * s - 0.5 <= x1 - x0 <= 16 * s + 0.5 and 530 * s <= int(500 * s) + (x0 + x1) / 2 <= 550 * s]
            if c: return {'g': int(r0), 'gap': [int(500 * s) + c[0][0], int(500 * s) + c[0][1]]}
    return None

def tiles(block, width, row=ROW):
    """The four tiles [x0, y0, x1, y1] (top-left, top-right, bottom-left, bottom-right) and how much of each is on the counted part."""
    s = width / 1080
    g, (gx0, gx1) = block['g'], block['gap']
    out = {}
    for rname, (y0, y1) in (('top', (g - row * s, g)), ('bottom', (g + GAP * s, g + (GAP + row) * s))):
        for cname, (x0, x1) in (('left', (0, gx0)), ('right', (gx1, width))):
            vis = max(0, min(y1, SEEN[1] * s) - max(y0, SEEN[0] * s)) / (y1 - y0)
            out[f'{rname}-{cname}'] = {'box': [int(x0), int(max(y0, SEEN[0] * s)), int(x1), int(min(y1, SEEN[1] * s))], 'seen': round(float(vis), 2)}
    return out

def analyse(mp4, first, row=ROW):
    """{'block', 'state': {tile: 'moved'|'still'|'off'}, 'share': {tile: share of seconds that moved}} from a 540x1200 recording and its first frame."""
    block = find_block(first)
    if not block: return {'block': None}
    raw = subprocess.run(['ffmpeg', '-v', 'error', '-i', str(mp4), '-vf', f'fps={FPS},scale={W}:{H},format=gray', '-f', 'rawvideo', '-'], capture_output=True).stdout
    n = W * H
    f = np.frombuffer(raw, np.uint8)[: len(raw) // n * n].reshape(-1, H, W).astype(float)
    # the phone's recorder writes a frame only when the screen changes: almost none means nothing played
    still = len(f) < 3
    k = W / first.size[0]
    state, share = {}, {}
    for name, t in tiles(block, first.size[0], row).items():
        if t['seen'] < 0.25: state[name] = 'off'; continue
        if still: state[name], share[name] = 'still', 0.0; continue
        x0, y0, x1, y1 = t['box']
        a, b, c, d = int(x0 * k), int(y0 * k), max(int(x1 * k), int(x0 * k) + 1), max(int(y1 * k), int(y0 * k) + 1)
        moved = np.abs(np.diff(f[:, b:d, a:c], axis=0)).mean((1, 2)) > 1.5
        share[name] = round(float(moved.mean()), 2)
        state[name] = 'moved' if moved.mean() > 0.5 else 'still'
    return {'block': block, 'g': round(block['g'] * 1080 / first.size[0]), 'state': state, 'share': share}

def compare(name, y, o):
    """Which tiles move in each app at this position, when they differ."""
    def f(key, what): return [{'kind': 'shorts', 'id': f'shorts:{name}:{key}', 'screen': name, 'what': what}]
    if not y or not y.get('block'): return f('unread', "No Shorts block found in YouTube's recording: fix the flow")
    if not o or not o.get('block'): return f('none', 'Ours shows no Shorts block of four tiles where YouTube does')
    if not y.get('state') or not o.get('state'): return f('unread', 'A recording of the Shorts block was too short to read')
    mv = lambda m: ', '.join(f'{t} {v}' for t, v in m.items() if v != 'off') or 'none on screen'
    if y['state'] != o['state']:
        return f('moves', f"Block at g={y['g']} in YouTube, g={o['g']} in ours. Tiles: YouTube {mv(y['state'])}; ours {mv(o['state'])}")
    return []

def table(run, names):
    """Per position: the block's g and each tile's state, YouTube against ours (text lines)."""
    import json
    tiles_ = ['top-left', 'top-right', 'bottom-left', 'bottom-right']
    rows = ['position  side     g     ' + '  '.join(f'{t:12}' for t in tiles_)]
    for n in names:
        p = run / f'{n}.shorts.json'
        if not p.exists(): continue
        d = json.load(open(p))
        for side, label in (('yt', 'YouTube'), ('ours', 'ours')):
            r = d.get(side)
            if not r or not r.get('block'): rows.append(f'{n:9} {label:8} ' + ('no block found' if r else 'not reached')); continue
            st = r.get('state') or {}
            rows.append(f"{n:9} {label:8} {r.get('g', '?'):<5} " + '  '.join(f'{st.get(t, "?"):12}' for t in tiles_))
    return rows
