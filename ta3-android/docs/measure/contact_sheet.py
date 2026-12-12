# sheet.py rec t0 t1 n cols out width
import sys,subprocess,json,numpy as np
from PIL import Image,ImageDraw
p,t0,t1,n,cols,out,w=sys.argv[1],float(sys.argv[2]),float(sys.argv[3]),int(sys.argv[4]),int(sys.argv[5]),sys.argv[6],int(sys.argv[7])
h=w*2400//1080
pts=json.load(open(p+'-frames.json'))['pts'];tt=json.load(open(p+'-frames.json'))['t'][0]
raw=subprocess.run(['ffmpeg','-v','error','-ss',str(max(0,t0-.02)),'-copyts','-i',p+'.mp4','-to',str(t1),'-vf',f'showinfo,scale={w}:{h}','-fps_mode','passthrough','-f','rawvideo','-pix_fmt','rgb24','-'],capture_output=True).stdout
F=np.frombuffer(raw,np.uint8).reshape(-1,h,w,3)
P=[x for x in pts if x>=t0-.0201][:len(F)]
want=np.linspace(t0,t1,n);idx=[]
for q in want:
    i=int(np.argmin([abs(x-q) for x in P])); 
    if i not in idx: idx.append(i)
T=json.load(open(p+'-touches.json'))
rows=-(-len(idx)//cols); im=Image.new('RGB',(cols*w,rows*(h+14)))
d=ImageDraw.Draw(im)
for k,i in enumerate(idx):
    x,y=k%cols*w,k//cols*(h+14)
    im.paste(Image.fromarray(F[i]),(x,y+14)); s=f'{P[i]:.3f}'
    for g in T:
        a,b=g['start']-tt,g['end']-tt
        if a<=P[i]<=b:
            q=[z for z in g['p'] if z[0]-tt<=P[i]+.004 and z[1] is not None and z[2] is not None]
            if q:
                q=q[-1]; s+=' *'; cx,cy=x+q[1]*w/1080,y+14+q[2]*w/1080; d.ellipse([cx-6,cy-6,cx+6,cy+6],outline=(0,255,0),width=2)
    d.text((x+2,y+1),s,fill=(255,255,0))
im.save(out)
