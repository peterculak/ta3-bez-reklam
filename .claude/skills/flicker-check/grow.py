"""The intended movement: a tile's picture growing into the picture of the page it opens, and back (Flight.kt).

Every frame must be: the two screens mixed, without their pictures, and over them one box between the two places with the
two pictures mixed in it. How far the box is on its way is found for each frame, so a jump, a turn, an empty box or
anything else on the screen that moves still shows up as a fault.
"""
import os
import numpy as np
from PIL import Image

K=4                      # the analyser's pictures are the screen / 4
BG=np.array([0,5,13],np.float32)
BAR=2167//K              # the app's bottom bar lies over everything
D=os.path.dirname(os.path.abspath(__file__))

def places():
    tiles,pages={},[]
    for line in open(f'{D}/scenarios.txt'):
        if not line.startswith('@'): continue
        kind,*scen,name,box=line[1:].split()
        v=[None if x=='?' else float(x)/K for x in box.split(',')]
        if kind=='tile':
            for s in scen[0].split('+'): tiles.setdefault(s,[]).append((name,v))
        else: pages.append((name,v))
    return tiles,pages

class Fit: pass

class Grow:
    OTHER=0.45           # another page differs in more of the height (measured: 0.65 and up) than a tapped tile's shade or a video in its card
    TH=14                # edges of a picture that is being scaled never fall on the same pixels
    def __init__(s,f,bursts,scenario):
        s.f=f; t,s.pages=places(); s.tiles=t.get(scenario,[])
        s.still=[]       # screens at rest seen in this recording: Back on the way never shows the whole page
        for a,b in bursts:
            for i in (a,b):
                if all(s.other(i,j) for j in s.still): s.still.append(i)
        s.ep={}

    def other(s,i,j): return (np.abs(s.f[i][26:BAR]-s.f[j][26:BAR]).mean((1,2))>2).mean()>s.OTHER

    @staticmethod
    def cut(img,r):
        x0,y0,x1,y1=r; c=img[max(0,round(y0)):round(y1),round(x0):round(x1)]
        return Image.fromarray(c.astype(np.uint8))

    @staticmethod
    def cover(c,w,h):
        k=max(w/c.width,h/c.height); W,H=w/k,h/k; x=max(0,(c.width-W)/2); y=max(0,(c.height-H)/2)
        return np.asarray(c.resize((max(1,round(w)),max(1,round(h))),Image.BILINEAR,(x,y,min(c.width,x+W),min(c.height,y+H))),np.float32)

    def scene(s,L,G,T,P):
        """The list L and page G without their pictures, and the pictures."""
        a,b=s.f[L].copy(),s.f[G].copy(); out=[]
        for img,r in ((a,T),(b,P)):
            out.append(s.cut(img,(r[0],r[1],r[2],min(r[3],BAR))))
            img[max(0,round(r[1])):min(BAR,round(r[3])),round(r[0]):round(r[2])]=BG
        a[:26]=0; b[:26]=0
        return a,b,out[0],out[1],T,P

    def frame(s,x,sc,p,whole=False):
        a,b,ta,pa,T,P=sc
        box=[T[i]+(P[i]-T[i])*p for i in range(4)]
        # what is under the bottom bar isn't in the cut either: boxes are as high as what can be seen
        bar=BAR*x.shape[0]/600; ya=min(T[3],bar); yb=min(P[3],bar); y1=ya+(yb-ya)*p
        X0,Y0,X1,Y1=round(box[0]),round(box[1]),round(box[2]),round(y1)
        S=s.cover(ta,X1-X0,Y1-Y0); Q=s.cover(pa,X1-X0,Y1-Y0)
        out=np.zeros_like(x); ins=np.zeros(x.shape[:2],bool); ins[Y0:Y1,X0:X1]=True; ins[:26*x.shape[0]//600]=False
        def mix(m,u,v):
            A=np.stack([u.ravel(),v.ravel()],1); G=A.T@A+np.eye(2)*50; c=np.clip(np.linalg.solve(G,A.T@m.ravel()),0,1.05)
            return (A@c).reshape(m.shape),c
        o,c1=mix(x[~ins],a[~ins],b[~ins]); out[~ins]=o
        u=np.zeros_like(x); v=np.zeros_like(x); u[Y0:Y1,X0:X1]=S; v[Y0:Y1,X0:X1]=Q
        o,c2=mix(x[ins],u[ins],v[ins]); out[ins]=o
        e=np.abs(x-out)
        if whole:
            q=e.reshape(20,30,9,30,3).mean((1,3,4)); return (float(q.max()),int(q.argmax()//9)),c1.sum(),c2.sum()
        return float(e.mean())

    @staticmethod
    def half(sc):
        a,b,ta,pa,T,P=sc; h=lambda c: c.resize((max(1,c.width//2),max(1,c.height//2)),Image.BOX)
        return a[::2,::2],b[::2,::2],h(ta),h(pa),[v/2 for v in T],[v/2 for v in P]

    def way(s,x,sc):
        x=x[::2,::2]; sc=s.half(sc)
        g=np.linspace(0,1,21); e=[s.frame(x,sc,p) for p in g]; p=g[int(np.argmin(e))]
        for d in (0.025,0.0125,0.00625,0.003):
            c=[q for q in (p-d,p,p+d) if 0<=q<=1]; p=c[int(np.argmin([s.frame(x,sc,q) for q in c]))]
        return float(p)

    def episode(s,G,w):
        """Where the first episode's picture begins on page G: its top edge runs the whole width between the margins."""
        if G not in s.ep:
            x=s.f[G]; l,r=round(w[0])+3,round(w[2])-3
            d=np.abs(np.diff(x[:,l:r],axis=0)).mean(2); lit=(d>3).mean(1)+d.mean(1)/200
            h=(w[2]-w[0])*9/16; best=[]
            for y in np.argsort(-lit)[:12]:
                y=int(y)+1
                # below it a picture, above it and beside it only the page
                if y<60 or y>BAR-40: continue
                if np.abs(x[y-4:y-1,l:r]-BG).mean()>4 or np.abs(x[y:min(BAR,int(y+h)),2:round(w[0])-2]-BG).mean()>4: continue
                if np.abs(x[y+4:min(BAR,int(y+h))-4,l:r]-BG).mean()<8 or x[y+2:y+6,l:r].mean()>240: continue
                best.append(y)
            s.ep[G]=min(best) if best else None
        return s.ep[G]

    def rests(s,q,page,r):
        """Frame q is the [page] at rest, with its picture (at r) there, although perhaps another one: its video fades in."""
        y0,y1,x0,x1=max(26,round(r[1])),min(BAR,round(r[3])),max(0,round(r[0])),round(r[2])
        d=np.abs(s.f[q]-s.f[page]); d[y0:y1,x0:x1]=0; d[BAR:]=0
        if d.reshape(20,30,9,30,3).mean((1,3,4)).max()>5: return False
        empty=lambda k: (np.abs(s.f[k][y0:y1,x0:x1]-BG).mean(2)<4).mean()
        return empty(q)<empty(page)+0.15

    def fit(s,i,j,plain):
        """Frames i+1..j as growth between a tile and a page, or None if that explains them no better."""
        if not s.tiles: return None
        k=sorted(range(len(plain)),key=lambda q:-plain[q])[:12]; k=[k[q] for q in (0,len(k)//3,2*len(k)//3) if q<len(k)]
        same=not s.other(i,j); pairs=[p for g in s.still if s.other(i,g) for p in ((i,g),(g,i))] if same else [(i,j),(j,i)]
        best=None
        # a plain blend explains it as well: also one turned round before the other page (G) was all there
        h=lambda q: s.f[q][::4,::4]        # which tile and page: a small picture is enough for that
        base=min([np.mean([s.two(h(i+1+q),h(L),h(G)) for q in k]) for L,G in pairs]+[np.mean([s.two(h(i+1+q),h(i),h(j)) for q in k])])
        if base<0.7: return None
        for L,G in pairs:
            for tn,T in s.tiles:
                for pn,P in s.pages:
                    if P[1] is None:
                        y=s.episode(G,P)
                        if y is None: continue
                        P=[P[0],y,P[2],y+(P[2]-P[0])*9/16]
                    sc=s.scene(L,G,T,P); hc=s.half(s.half(sc)); e=np.mean([min(s.frame(h(i+1+q),hc,p) for p in np.linspace(0,1,15)) for q in k])
                    if best is None or e<best[0]: best=(e,sc,f'{tn} -> {pn}' if L==i else f'{pn} -> {tn}',L,G)
        if best is None or best[0]>0.6*base: return None
        r=Fit(); r.name=best[2]; r.TH=s.TH; r.res=[]; r.way=[]; r.empty=[]
        for q in range(i+1,j+1):
            p=s.way(s.f[q],best[1]); e,c1,c2=s.frame(s.f[q],best[1],p,True)
            T,P=best[1][4:]; at=lambda page,r: any(s.rests(q,k,r) for k in (page,i,j) if not s.other(k,page))
            rest=1. if at(best[4],P) else 0. if at(best[3],T) else None
            if rest is not None and abs(p-rest)>0.5: p=rest
            r.way.append(p); r.res.append(e)
            if min(c1,c2)<0.8 and rest is None: r.empty.append(q-i-1)
        return r

    @staticmethod
    def two(x,I,F):
        A=np.stack([I.ravel(),F.ravel()],1); c=np.clip(np.linalg.solve(A.T@A+np.eye(2),A.T@x.ravel()),0,1)
        return float(np.abs(x-(A@c).reshape(x.shape)).mean())
