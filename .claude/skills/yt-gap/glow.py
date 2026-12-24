"""How a page's glow behaves while a video plays, measured from a recording: not its colours, which depend on the video, but
where it is, how far it reaches, how often it changes, how long each change takes and whether it follows the picture.

A recording named glow* is read at 108x240 and 30 frames a second (one frame 78 KB, so 20 s stay under 50 MB)."""
import subprocess
import numpy as np

W, H, FPS = 108, 240, 30

def lab(c):
    c = np.asarray(c, float) / 255
    c = np.where(c > 0.04045, ((c + 0.055) / 1.055) ** 2.4, c / 12.92)
    xyz = c @ np.array([[0.4124, 0.2126, 0.0193], [0.3576, 0.7152, 0.1192], [0.1805, 0.0722, 0.9505]]) / [0.9505, 1, 1.089]
    f = np.where(xyz > 0.008856, np.cbrt(xyz), 7.787 * xyz + 16 / 116)
    return np.stack([116 * f[..., 1] - 16, 500 * (f[..., 0] - f[..., 1]), 200 * (f[..., 1] - f[..., 2])], -1)

def frames(mp4):
    raw = subprocess.run(['ffmpeg', '-v', 'error', '-i', str(mp4), '-vf', f'fps={FPS},scale={W}:{H}', '-pix_fmt', 'rgb24', '-f', 'rawvideo', '-'],
                         capture_output=True).stdout
    n = W * H * 3
    return np.frombuffer(raw, np.uint8)[: len(raw) // n * n].reshape(-1, H, W, 3)

def video_band(f):
    """The rows of the picture that plays: the longest run of rows that keep changing, in the upper part of the screen."""
    move = np.abs(np.diff(f[:, :, :, 1].astype(np.int16), axis=0)).mean((0, 2))
    busy = move > max(0.6, np.percentile(move, 90) * 0.25)
    best, cur = (0, 0), None
    for y in range(int(H * 0.7)):
        if busy[y] and cur is None: cur = y
        if (not busy[y] or y == int(H * 0.7) - 1) and cur is not None:
            if y - cur > best[1] - best[0]: best = (cur, y)
            cur = None
    return best

def plain_colour(rows):
    """The colour of the plain pixels of these rows (the glow), not of texts, icons or pictures; None where there are too few."""
    r = rows.astype(np.int16)
    flat = np.abs(np.diff(r, axis=1)).sum(-1) < 6
    px = r[:, 1:][flat]
    return np.median(px, 0) if len(px) > flat.size * 0.4 else None

def edge_colour(rows):
    """The glow's colour in these rows, read at the page's left and right edges (4 % of the width each), where no text or
    button ever is: the title and buttons under the picture would leave too few plain pixels in the middle."""
    e = np.concatenate([rows[:, :4], rows[:, -4:]], axis=1).reshape(-1, 3).astype(np.int16)
    return np.median(e, 0)

def analyse(mp4, dp_per_row):
    f = frames(mp4)
    if len(f) < FPS * 3: return None
    top, bottom = video_band(f)
    if bottom - top < 10: return {'video': None}
    out = {'video_rows': [top, bottom], 'seconds': round(len(f) / FPS, 1)}

    # the glow just under the picture, and the picture itself, frame by frame
    under = [edge_colour(fr[bottom + 2: bottom + 10]) for fr in f]
    ok = [u is not None for u in under]
    if sum(ok) < len(f) * 0.5: return {**out, 'glow': False}
    g = lab(np.array([u if u is not None else under[ok.index(True)] for u in under]))
    src = lab(f[:, top:bottom].reshape(len(f), -1, 3).mean(1))

    # where it reaches: how far below the picture the page's margins differ from the page's own colour, as a share of its strength.
    # The page's own is the darkest place within 230 dp under the picture: further down are pictures and ads that go from edge
    # to edge (read there, YouTube's reach came out as 240-480 dp where it is 128)
    some = f[::FPS]
    ys = range(bottom + 2, min(H - 26, bottom + 2 + int(230 / dp_per_row)), 2)
    by_row = [np.median([edge_colour(fr[y: y + 2]) for fr in some], 0) for y in ys]
    page = lab(min(by_row, key=lambda c: c.sum()))
    prof = [np.linalg.norm(lab(c) - page) for c in by_row]
    prof = np.array(prof)
    s0 = np.nanmax(prof[:4]) if len(prof) >= 4 and not np.all(np.isnan(prof[:4])) else 0
    strength = float(np.linalg.norm(g - page, axis=1).mean())
    out['glow'] = strength > 3
    if not out['glow']: return {**out, 'strength': round(strength, 1)}
    reach = next((i * 2 for i, v in enumerate(prof) if not np.isnan(v) and v < 0.1 * s0), len(prof) * 2) if s0 else 0
    out['reach_dp'] = round(reach * dp_per_row)
    out['falloff'] = [round(float(v / s0), 2) if s0 and not np.isnan(v) else None for v in prof[: max(1, reach // 2 + 1): max(1, reach // 16)]][:9]

    # above the picture too (the status bar tinted)?
    above = [edge_colour(fr[1:max(2, top - 1)]) for fr in f[::FPS]] if top > 4 else []
    out['above'] = bool(above) and np.mean([np.linalg.norm(lab(c) - page) for c in above if c is not None] or [0]) > 3

    # changes: frames where the glow moves, grouped into separate changes
    d = np.linalg.norm(np.diff(g, axis=0), axis=1)
    moving = d > 0.35
    changes, start = [], None
    for i, m in enumerate(moving):
        if m and start is None: start = i
        if not m and start is not None:
            if not moving[i:i + 3].any():
                if d[start:i].sum() > 2: changes.append((start, i))
                start = None
    if start is not None and d[start:].sum() > 2: changes.append((start, len(moving)))
    out['changes'] = len(changes)
    out['changes_per_10s'] = round(len(changes) / (len(f) / FPS) * 10, 1)
    if len(changes) > 1:
        out['every_s'] = round(float(np.median(np.diff([c[0] for c in changes]))) / FPS, 2)
    if changes:
        out['change_ms'] = round(float(np.median([c[1] - c[0] for c in changes])) / FPS * 1000)
        # gradual (a fade) or in one step: the share of the change done in its biggest frame
        out['one_step'] = round(float(np.median([d[a:b].max() / d[a:b].sum() for a, b in changes])), 2)

    # does it follow the picture, and how late: colour (a*, b*) of the glow against the picture's, shifted
    def norm(x): x = x - x.mean(0); return x / (np.linalg.norm(x) or 1)
    gs, ss = norm(g[:, 1:]), norm(src[:, 1:])
    best = max(range(0, FPS * 3), key=lambda k: float((gs[k:] * ss[:len(ss) - k]).sum()))
    out['follows'] = round(float((gs[best:] * ss[:len(ss) - best]).sum()), 2)
    out['late_ms'] = round(best / FPS * 1000)
    # its colour against the picture's: the same hue, how much paler
    hg, hs = np.degrees(np.arctan2(g[:, 2], g[:, 1])), np.degrees(np.arctan2(src[:, 2], src[:, 1]))
    out['hue_shift'] = round(float(np.median((hg - hs + 180) % 360 - 180)))
    out['chroma'] = round(float(np.median(np.hypot(g[:, 1], g[:, 2]) / np.maximum(np.hypot(src[:, 1], src[:, 2]), 1))), 2)
    out['lightness'] = round(float(np.median(g[:, 0] / np.maximum(src[:, 0], 1))), 2)
    return out

def compare(name, y, o):
    """Findings: what differs in behaviour, with both numbers."""
    found = []
    def add(key, what): found.append({'kind': 'glow', 'id': f'glow:{name}:{key}', 'screen': name, 'what': what})
    if not y or not y.get('video_rows'): return [{'kind': 'glow', 'id': f'glow:{name}:unread', 'screen': name, 'what': 'No playing picture found in YouTube\'s recording: fix the flow'}]
    if not o or not o.get('video_rows'): return [{'kind': 'glow', 'id': f'glow:{name}:unread', 'screen': name, 'what': 'No playing picture found in our recording'}]
    if y.get('glow') and not o.get('glow'): return [{'kind': 'glow', 'id': f'glow:{name}:none', 'screen': name, 'what': 'YouTube has a glow under the picture, ours none'}]
    if not y.get('glow'):
        return [] if not o.get('glow') else [{'kind': 'glow', 'id': f'glow:{name}:extra', 'screen': name, 'what': 'Ours has a glow, YouTube none here'}]
    if abs(y['reach_dp'] - o['reach_dp']) > max(16, 0.25 * y['reach_dp']):
        add('reach', f"Reaches {y['reach_dp']} dp under the picture in YouTube, {o['reach_dp']} dp in ours (falloff YouTube {y['falloff']}, ours {o['falloff']})")
    if y['above'] != o['above']:
        add('above', f"Above the picture: {'tinted' if y['above'] else 'plain'} in YouTube, {'tinted' if o['above'] else 'plain'} in ours")
    ry, ro = y['changes_per_10s'], o['changes_per_10s']
    if abs(ry - ro) > max(1, 0.4 * ry):
        add('rate', f"Changes {ry} times in 10 s in YouTube" + (f" (every {y['every_s']} s)" if 'every_s' in y else '') +
            f", {ro} in ours" + (f" (every {o['every_s']} s)" if 'every_s' in o else ''))
    if 'change_ms' in y and 'change_ms' in o and abs(y['change_ms'] - o['change_ms']) > max(100, 0.3 * y['change_ms']):
        add('fade', f"One change takes {y['change_ms']} ms in YouTube, {o['change_ms']} ms in ours")
    if 'one_step' in y and 'one_step' in o and abs(y['one_step'] - o['one_step']) > 0.25:
        add('step', f"YouTube's changes {'jump' if y['one_step'] > 0.6 else 'fade'} ({y['one_step']} of a change in one frame), ours {'jump' if o['one_step'] > 0.6 else 'fade'} ({o['one_step']})")
    if (y['follows'] > 0.5) != (o['follows'] > 0.5):
        add('follows', f"{'Follows' if y['follows'] > 0.5 else 'Doesn’t follow'} the picture in YouTube ({y['follows']}), {'follows' if o['follows'] > 0.5 else 'doesn’t'} in ours ({o['follows']})")
    elif y['follows'] > 0.5 and abs(y['late_ms'] - o['late_ms']) > 250:
        add('late', f"Follows the picture {y['late_ms']} ms late in YouTube, {o['late_ms']} ms in ours")
    if abs(y['chroma'] - o['chroma']) > 0.25:
        add('chroma', f"Colour strength against the picture's: {y['chroma']} in YouTube, {o['chroma']} in ours")
    if abs(y['lightness'] - o['lightness']) > 0.2:
        add('lightness', f"Lightness against the picture's: {y['lightness']} in YouTube, {o['lightness']} in ours")
    return found
