"""opening.py [rounds]: how long opening a show and going back take on the phone, in ms after the tap, from the system's own
frame times: until nothing moves any more, and the longest frame (the one that builds the page). When movement starts is in the
recordings: see "starts" in analyse.py's report."""
import subprocess,sys,statistics as st
N=int(sys.argv[1]) if len(sys.argv)>1 else 6
def sh(c): return subprocess.run(['adb','shell',c],capture_output=True,text=True).stdout
def frames(action):
    out=sh(f'dumpsys gfxinfo com.ta3.downloader reset >/dev/null; {action}; sleep 0.9; dumpsys gfxinfo com.ta3.downloader framestats')
    rows=[]; head=None
    for l in out.splitlines():
        if l.startswith('Flags,'): head=l.split(',')
        elif head and l[:1].isdigit() and l.count(',')>15: rows.append(dict(zip(head,l.split(','))))
    rows=[{k:int(v) for k,v in r.items() if k and v.lstrip('-').isdigit()} for r in rows]
    rows=[r for r in rows if r['FrameCompleted']>r['IntendedVsync']]
    t0=rows[0]['IntendedVsync']; run=[rows[0]]        # the frame that answers the tap
    for r in rows[1:]:
        if r['IntendedVsync']-run[-1]['FrameCompleted']>90e6: break
        run.append(r)
    work=[(r['FrameCompleted']-r['IntendedVsync'])/1e6 for r in run]
    gaps=[(b['FrameCompleted']-a['FrameCompleted'])/1e6 for a,b in zip(run,run[1:])]
    return (run[-1]['FrameCompleted']-t0)/1e6,max(work),max(gaps),sum(g>17 for g in gaps),len(run)
def show(name,setup,tap):
    sh(setup); a=[]; b=[]
    for k in range(N+1):
        x=frames(tap); sh('sleep 0.8'); y=frames('input keyevent 4'); sh('sleep 0.5')
        if k: a.append(x); b.append(y)       # the first one fills the caches
    for n,v in ((name+' opens',a),(name+' back',b)):
        m=[st.median(c) for c in zip(*v)]
        print(f'{n:16} all done {m[0]:4.0f} ms  longest frame {m[1]:3.0f}  longest wait between frames {m[2]:3.0f}  late {m[3]:.0f} of {m[4]:.0f}')
home='input tap 324 2230; sleep 0.3; input tap 324 2230; sleep 1;'
show('TA3 show',home+'input tap 258 552; sleep 2','input tap 282 1437')
show('JOJ show',home+'input tap 258 1040; sleep 2','input tap 800 1400')
