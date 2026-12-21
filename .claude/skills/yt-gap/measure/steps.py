import sys, time, subprocess
sys.path.insert(0, '/Users/peter2/src/ta3-downloader/.claude/skills/yt-gap')
import gap
from pathlib import Path
gap.SERIAL = '1C211FDF6000D9'
out = Path(sys.argv[1]); out.mkdir(exist_ok=True); side = sys.argv[2]
gap.sh('cmd media_session volume --stream 3 --set 0')
r = gap.Runner(side, out)
try:
    if side == 'yt':
        for s in (['start'], ['wait', '3'], ['toshorts']): r.step(s)
    else:
        for s in (['start'], ['xy', '324', '2262'], ['wait', '1.5'], ['tap', 'YouTube'], ['wait', '4'], ['toshorts']): r.step(s)
    moves = [-150]*9 + [150]*9   # up the page (block moves up) then back down
    for i, d in enumerate([0] + moves):
        if d: r.step(['drag', '540', '1500', '540', str(1500 + d), '800']); r.step(['wait', '1'])
        r.step(['rec', f'p{i}']); r.step(['endrec', '5'])
        subprocess.run(['adb','-s',gap.SERIAL,'exec-out','screencap','-p'], stdout=open(out/f'p{i}.{side}.png','wb'))
finally:
    gap.sh('cmd media_session volume --stream 3 --set 2')
    gap.sh(f'am force-stop {"com.google.android.youtube" if side=="yt" else "com.ta3.downloader"}')
