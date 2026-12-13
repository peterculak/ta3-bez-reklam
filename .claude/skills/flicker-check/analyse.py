import subprocess,sys,re,os,multiprocessing
for v in ('VECLIB_MAXIMUM_THREADS','OPENBLAS_NUM_THREADS'): os.environ[v]='1'   # the changes already share the cores
from grow import Grow
import numpy as np
from PIL import Image,ImageDraw
S=os.environ['FLICKER_OUT']; n=sys.argv[1]; TH=float(sys.argv[2]) if len(sys.argv)>2 else 5
W,H=270,600
p=subprocess.run(['ffmpeg','-hide_banner','-i',f'{S}/rec/{n}.mp4','-fps_mode','passthrough','-vf',f'scale={W}:{H},showinfo','-f','rawvideo','-pix_fmt','rgb24','-'],capture_output=True)
ts=[float(x) for x in re.findall(r'pts_time:([\d.]+)',p.stderr.decode())]
f=np.frombuffer(p.stdout,np.uint8).reshape(-1,H,W,3)
m=min(len(ts),len(f)); f=f[:m].astype(np.float32); f[:,:26]=0
d=[0]+[np.abs(f[i]-f[i-1]).reshape(20,30,9,30,3).mean((1,3,4)).max() for i in range(1,m)]
keep=[i for i in range(m) if d[i]>1.5]
b=[]
for i in keep:
    if b and ts[i]-ts[b[-1][-1]]<0.18: b[-1].append(i)
    else: b.append([i])
out=[]
def detail(x): return np.abs(np.diff(x[40:540],axis=1)).mean()+np.abs(np.diff(x[40:540],axis=0)).mean()   # page only: no clock, no tab bar
def turned(w,least):
    """How often the movement w turns round and goes at least that far the other way."""
    n=way=0; far=w[0]
    for x in w[1:]:
        if way==0:
            if abs(x-far)>=least: way=1 if x>far else -1; far=x
        elif (x-far)*way>0: far=x
        elif (far-x)*way>=least: n+=1; way=-way; far=x
    return n
# the app's own start in a recording that begins with Q: an empty screen then is the system's
start=3.5 if os.path.exists(f'{S}/{n}.steps') and open(f'{S}/{n}.steps').read().split(';')[0].strip()=='Q' else 0
total={'SHIFT':0,'BLANK':0}; grown=0
grow=Grow(f,[(g[0]-1,g[-1]) for g in b],n)
def measure(k):
    """Change k: how far each frame is from a mix of the screens before and after, and its growth if it is one."""
    g=b[k]
    I=f[g[0]-1]; F=f[g[-1]]; res=[]
    A=np.stack([I.ravel(),F.ravel()],1); G=A.T@A+np.eye(2)
    for i in range(g[0],g[-1]+1):
        x=np.clip(np.linalg.solve(G,A.T@f[i].ravel()),0,1)
        r=np.abs(f[i]-(A@x).reshape(H,W,3)).reshape(20,30,9,30,3).mean((1,3,4)); res.append((r.max(),int(r.argmax()//9)))
    bad=any(r>TH for r,_ in res)
    # a picture that grows from its tile into the page (or back) is intended: then each frame is measured against that instead
    return res,grow.fit(g[0]-1,g[-1],[x[0] for x in res]) if bad else None
# the changes don't depend on each other: side by side, the longest first
with multiprocessing.get_context('fork').Pool() as pool:
    done={k:pool.apply_async(measure,(k,)) for k in sorted(range(len(b)),key=lambda k:-len(b[k]))}
    done={k:v.get() for k,v in done.items()}
for k,g in enumerate(b):
    I=f[g[0]-1]; F=f[g[-1]]; res,fit=done[k]
    bad=[(g[0]+j,r) for j,(r,_) in enumerate(res) if r>TH]
    if fit:
        grown+=1; res=fit.res; bad=[(g[0]+j,r) for j,(r,_) in enumerate(res) if r>fit.TH]
        w=fit.way; steps=[abs(w[j]-w[j-1]) for j in range(1,len(w))]; jump=[g[0]+j+1 for j,x in enumerate(steps) if x>0.3]
        # going back and forth: more than the one turn of a Back on the way. A frame can be measured up to 0.07 off,
        # so only a way back of more than 0.1 counts; smaller ones are said as a wobble, to look at
        turns=turned(w,0.1); small=turned(w,0.02)
        moving=[j for j in range(len(w)) if 0.005<w[j]<0.995]
        print(f"b{k} GROWS {fit.name} way {' '.join(f'{x:.2f}' for x in w)}")
        if moving: print(f"   moving {(ts[min(g[0]+moving[-1]+1,m-1)]-ts[g[0]+moving[0]-1])*1000:.0f}ms, largest step {max(steps):.2f}")
        for i in jump: bad.append((i,99)); print(f"   JUMP at #{i}")
        if turns>1: bad.append((g[0],99)); print(f"   BACK AND FORTH {turns} turns")
        elif small>1: bad.append((g[0],99)); print(f"   wobble, {small} small turns")
        for j in fit.empty: bad.append((g[0]+j,98)); print(f"   EMPTY picture or page at #{g[0]+j}")
        bad=sorted(dict(bad).items())
    mx=max(res); print(f"b{k} {ts[g[0]]*1000:.0f}-{ts[g[-1]]*1000:.0f}ms frames {len(g)} detour max {mx[0]:.0f} at y={mx[1]*5}% ; {len(bad)} bad" + (f" #{bad[0][0]}-#{bad[-1][0]}" if bad else ''))
    # BLANK: the page goes almost empty although there is content before and after
    e0,e1=detail(I),detail(F); low=0.35*min(e0,e1)
    blank=[i for i in range(g[0],g[-1]) if detail(f[i])<low] if min(e0,e1)>1 else []
    if blank and ts[blank[0]]<start: print(f"   app start, empty for {(ts[blank[-1]]-ts[blank[0]])*1000:.0f}ms")
    elif blank: total['BLANK']+=1; print(f"   BLANK {len(blank)} frames #{blank[0]}-#{blank[-1]}, {(ts[blank[-1]]-ts[blank[0]])*1000:.0f}ms")
    elif bad: total['SHIFT']+=1
    out.append((k,g[0]-1,0))
    # up to 8 spread over the bad ones
    if bad:
        sel=sorted(set(np.linspace(0,len(bad)-1,min(8,len(bad))).astype(int))); out+=[(k,bad[j][0],bad[j][1]) for j in sel if bad[j][0]!=g[-1]]
    out.append((k,g[-1],0))
for old in [x for x in os.listdir(f'{S}/shots') if re.match(re.escape(n)+r'_\d+\.png$',x)]: os.remove(f'{S}/shots/{old}')
w=180;h=400;C=10;R=4
for pg in range(0,len(out),C*R):
    part=out[pg:pg+C*R]; rows=(len(part)+C-1)//C
    im=Image.new('RGB',(C*(w+4),rows*(h+14)),(90,0,90)); dr=ImageDraw.Draw(im)
    for j,(k,i,r) in enumerate(part):
        x=(j%C)*(w+4); y=(j//C)*(h+14)
        im.paste(Image.fromarray(f[i].astype(np.uint8)).resize((w,h)),(x,y+13)); dr.text((x+2,y+1),f'b{k} #{i} {ts[i]*1000:.0f}ms'+(f' r{r:.0f}' if r else ''),fill=(255,120,120) if r else (255,255,0))
    im.save(f'{S}/shots/{n}_{pg//(C*R)}.png')
print(f"{n}: {total['BLANK']} blank, {total['SHIFT']} to look at, {len(b)} changes"+(f', {grown} grow' if grown else ''))
print(len(out),'cells',(len(out)+C*R-1)//(C*R),'pages')
