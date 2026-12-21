import sys, subprocess
sys.path.insert(0, '/Users/peter2/src/ta3-downloader/.claude/skills/yt-gap')
import shorts, numpy as np
from pathlib import Path
from PIL import Image
d = Path(sys.argv[1]); side = sys.argv[2]
W, H = 540, 1200
for i in range(int(sys.argv[3]) if len(sys.argv) > 3 else 6):
    mp4 = d/f'p{i}.{side}.mp4'; png = d/f'p{i}.{side}.png'
    if not mp4.exists(): continue
    first = Image.open(png).convert('RGB').resize((W, H))
    block = shorts.find_block(first)
    if not block: print(i, 'no block'); continue
    raw = subprocess.run(['ffmpeg','-v','error','-i',str(mp4),'-vf',f'fps=10,scale={W}:{H},format=gray','-f','rawvideo','-'],capture_output=True).stdout
    f = np.frombuffer(raw, np.uint8)[: len(raw)//(W*H)*(W*H)].reshape(-1,H,W).astype(float)
    g = round(block['g']*1080/W)
    line = []
    for name, t in shorts.tiles(block, W, shorts.ROWS[side]).items():
        if t['seen'] < 0.25: line.append(f'{name}:off'); continue
        x0,y0,x1,y1 = [int(v) for v in t['box']]
        m = np.abs(np.diff(f[:, y0:y1, x0:x1], axis=0)).mean((1,2)) > 1.5
        secs = ''.join('#' if m[s*10:(s+1)*10].mean() > 0.3 else '.' for s in range(len(m)//10))
        line.append(f'{name} seen{t["seen"]:.2f} {secs}')
    print(f'p{i} g{g} frames{len(f)}'); [print('   ', l) for l in line]
