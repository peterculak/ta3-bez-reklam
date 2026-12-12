# track.py rec t0 t1 -> prints t, finger y/x, left top right bottom, width
import sys,subprocess,json,numpy as np
p,t0,t1=sys.argv[1],float(sys.argv[2]),float(sys.argv[3]); every=int(sys.argv[4]) if len(sys.argv)>4 else 1
J=json.load(open(p+'-frames.json'));tt=J['t'][0]
P=[x for x in J['pts'] if t0-.0005<=x<=t1]
r=subprocess.Popen(['ffmpeg','-v','error','-ss',str(max(0,t0-.0005)),'-copyts','-i',p+'.mp4','-to',str(t1),'-fps_mode','passthrough','-f','rawvideo','-pix_fmt','gray','-'],stdout=subprocess.PIPE,stderr=subprocess.DEVNULL)
T=json.load(open(p+'-touches.json'))
def finger(t):
    for g in T:
        if g['start']-tt<=t<=g['end']-tt+.001:
            q=[z for z in g['p'] if z[0]-tt<=t and z[1] is not None and z[2] is not None]
            if q: return q[-1][1:]
W=1080;A=607.5/1080
MT=float(sys.argv[5]) if len(sys.argv)>5 else 1929.
def fit(f):
    f=f.astype(np.float32)
    H=np.minimum(np.abs(f[2:]-f[:-2]),50); V=np.minimum(np.abs(f[:,2:]-f[:,:-2]),50)
    ch=np.concatenate([np.zeros((H.shape[0],1)),np.cumsum(H,1)],1)
    cv=np.concatenate([np.zeros((1,V.shape[1])),np.cumsum(V,0)],0)
    def score(top,wd,rt):
        lf=rt-wd; h=np.round(wd*A).astype(int); bt=top+h
        m=14
        a=np.clip(lf+m,0,W);b=np.clip(rt-m,0,W)
        n=np.maximum(b-a,1)
        def hz(y): 
            y=np.clip(y-1,0,H.shape[0]-1); return (ch[y,b]-ch[y,a])/n
        def vt(x):
            ok=(x>2)&(x<W-2); xx=np.clip(x-1,0,V.shape[1]-1)
            y0=np.clip(top+m,0,2399);y1=np.clip(bt-m,0,2399)
            return np.where(ok,(cv[np.minimum(y1,cv.shape[0]-1),xx]-cv[np.minimum(y0,cv.shape[0]-1),xx])/np.maximum(y1-y0,1),12)
        s=[hz(top),hz(bt),vt(lf),vt(rt)]
        return sum(np.sqrt(np.maximum(x,0)) for x in s)
    best=None
    tp=np.arange(128,2270,1).astype(int);pp=(tp-128)/(MT-128)
    w=np.round(1080-529*np.minimum(pp,1.0)).astype(int);q=np.round(1080-24*np.minimum(pp,1.0)).astype(int)
    s=score(tp,w,q);G=[tp,w,q]
    for i in np.argsort(-s)[:6]:
        t,w,q=[g.ravel()[i] for g in G]
        g2=np.meshgrid(np.arange(t-3,t+4),np.arange(w-6,w+7),np.arange(q-5,q+6),indexing='ij')
        s2=score(*[g.ravel() for g in g2]);k=np.argmax(s2)
        if best is None or s2[k]>best[0]: best=(s2[k],)+tuple(int(g.ravel()[k]) for g in g2)
    return best
print('t finger top width right left bottom score')
for i,t in enumerate(P):
    b=r.stdout.read(1080*2400)
    if len(b)<1080*2400: break
    if i%every: continue
    s,tp,w,q=fit(np.frombuffer(b,np.uint8).reshape(2400,1080))
    print(f'{t:.3f} p={(tp-128)/(MT-128):.4f}',finger(t),tp,w,q,q-w,tp+round(w*A),round(float(s),1),flush=True)
