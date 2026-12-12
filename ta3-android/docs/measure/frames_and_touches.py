import subprocess,struct,re,json,sys
p=sys.argv[1]
out={}
b=open(p+'.mp4','rb').read()
i=b.rindex(b'#VV1NSC0PET1ME!#')
print(b[i:i+40])
n,=struct.unpack_from('<I',b,i+16); t=[x/1e6 for x in struct.unpack_from(f'<{n}Q',b,i+20)]
pts=[float(x) for x in subprocess.run(['ffprobe','-v','error','-select_streams','v','-show_entries','packet=pts_time','-of','csv=p=0',p+'.mp4'],capture_output=True,text=True).stdout.replace(',','').split()]
pts.sort()
print(len(t),len(pts),t[0],t[-1],[round(t[i]-t[0]-pts[i],4) for i in (0,100,1000,len(pts)-1)])
json.dump({'t':t,'pts':pts},open(p+'-frames.json','w'))
# touches
slot=0;S={};ev=[];cur={}
g=[]
for l in open(p+'-touch.txt'):
    m=re.match(r'\[\s*([\d.]+)\]\s+(\S+)\s+(\S+)\s+(\S+)',l)
    if not m: continue
    ts=float(m[1]);k=m[3];v=m[4]
    if k=='ABS_MT_SLOT': slot=int(v,16)
    elif k=='ABS_MT_TRACKING_ID':
        if v=='ffffffff':
            if slot in S: S[slot]['end']=ts; g.append(S.pop(slot))
        else: S[slot]={'slot':slot,'start':ts,'p':[]}; 
    elif k=='ABS_MT_POSITION_X' and slot in S: S[slot]['x']=int(v,16);S[slot]['d']=1
    elif k=='ABS_MT_POSITION_Y' and slot in S: S[slot]['y']=int(v,16);S[slot]['d']=1
    elif k=='SYN_REPORT':
        for s in S.values():
            if s.pop('d',0): s['p'].append((ts,s.get('x',cur.get('x')),s.get('y')))
OFF=474017.923
for s in g:
    s["start"]+=OFF;s["end"]+=OFF;s["p"]=[(q[0]+OFF,q[1],q[2]) for q in s["p"]]
g.sort(key=lambda s:s['start'])
json.dump(g,open(p+'-touches.json','w'))
for i,s in enumerate(g):
    a,b=s['p'][0],s['p'][-1]
    ys=[q[2] for q in s['p'] if q[2] is not None]
    print(i,'slot',s['slot'],f"{s['start']-t[0]:7.2f}-{s['end']-t[0]:7.2f}",a[1:],'->',b[1:],'y',min(ys),max(ys))
