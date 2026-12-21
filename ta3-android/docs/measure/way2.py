import numpy as np,sys,subprocess
name,tref,y0,y1,ta,tb=sys.argv[1],float(sys.argv[2]),int(sys.argv[3]),int(sys.argv[4]),float(sys.argv[5]),float(sys.argv[6])
pts=[float(x) for x in subprocess.check_output(['ffprobe','-v','error','-select_streams','v','-show_entries','frame=pts_time','-of','csv=p=0',name+'.mp4']).split()]
r=subprocess.Popen(['ffmpeg','-v','error','-i',name+'.mp4','-fps_mode','passthrough','-f','rawvideo','-pix_fmt','gray','-'],stdout=subprocess.PIPE)
W,H=540,1200; ref=min(range(len(pts)),key=lambda i:abs(pts[i]-tref)); t=None; rows=[]
for i,p in enumerate(pts):
    b=r.stdout.read(W*H)
    if len(b)<W*H: break
    F=np.frombuffer(b,np.uint8).reshape(H,W)[:,30:240].astype(np.float32)
    if i==ref: t=F[y0:y1].copy()
    if t is not None and ta<=p<=tb:
        h=y1-y0; sc=[np.abs(F[y:y+h]-t).mean() for y in range(0,H-h)]
        rows.append((p,int(np.argmin(sc))-y0,min(sc)))
trav=-rows[-1][1]; mv=[x for x in rows if x[1]<-3]; t0=mv[0][0]
print('travel',trav,'first move',round(t0,3),'n',len(pts))
print([(round((p-t0)*1000),round(-dy/trav,2),round(e)) for p,dy,e in rows if t0-.03<=p<=t0+.3])
