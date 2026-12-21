"""slide.py FRAMES_DIR FIRST LAST END_FRAME — where the picture that ends at the top of END_FRAME was in each frame.
Frames are 30 fps PNGs (ffmpeg -vf fps=30); compared at 270x600; prints frame:offset-from-end(px of 600)(match error)."""
import sys, numpy as np
from PIL import Image
d, a, b, end = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), int(sys.argv[4])
band = (80, 110)
def L(i): return np.asarray(Image.open(f'{d}/%03d.png' % i).convert('L').resize((270, 600)), np.float32)
t = L(end)[band[0]:band[1], 30:240]; h = t.shape[0]
for i in range(a, b + 1):
    F = L(i); sc = [np.abs(F[y:y + h, 30:240] - t).mean() for y in range(0, 600 - h)]
    y = int(np.argmin(sc)); print(f'{i}:{y - band[0]}({sc[y]:.0f})', end=' ')
print()
