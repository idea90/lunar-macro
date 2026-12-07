"""Moving-dark variant: cells that turned dark vs ~0.1 s ago. Usage like ball_sim.py; params via BP=K=V,..."""
import numpy as np, struct, sys, os
args=sys.argv[1:]; name=args.pop(0); fr=-1.6; to=0.1; verbose=None; evs=[]
while args:
    a=args.pop(0)
    if a=="--from": fr=float(args.pop(0))
    elif a=="--to": to=float(args.pop(0))
    elif a=="-v": verbose=float(args.pop(0))
    else: evs.append(float(a))
d=open(f"frames/{name}.bin","rb").read()
n,nx,ny=struct.unpack(">3i",d[:12]); X0,Y0,X1,Y1=struct.unpack(">4f",d[12:28]); p=28; F=[]
for i in range(n):
    t=struct.unpack(">d",d[p:p+8])[0]; p+=8; F.append((t,np.frombuffer(d[p:p+nx*ny],np.uint8).reshape(ny,nx).astype(float))); p+=nx*ny
P=dict(LAG=0.1,DIFF=30,DARK=70,MINC=2,MAXC=45,MINR=4,YMAX=0.78,TAPY=0.55,DROP=0.10,WIN=0.4)
for kv in os.environ.get("BP","").split(","):
    if "=" in kv: k,v=kv.split("="); P[k]=float(v)
jmax=int((P["YMAX"]-Y0)/(Y1-Y0)*ny)
def run(e):
    past=[]; hist=[]; fired=None
    for t,g in F:
        if not (e+fr<=t<=e+to): continue
        past.append((t,g)); past=[q for q in past if t-q[0]<=P["LAG"]+0.05]
        ref=past[0][1] if t-past[0][0]>=P["LAG"]*0.6 else None
        if ref is None: continue
        dd=ref-g; dd=dd-np.median(dd)
        m=(dd>P["DIFF"])&(g<P["DARK"]); m[jmax:]=False
        rn=m.sum(1); rn[rn>P["MAXC"]]=0
        rows=np.where(rn>=P["MINC"])[0]
        gs=[r for r in (np.split(rows,np.where(np.diff(rows)>3)[0]+1) if len(rows) else []) if len(r)>=P["MINR"]]
        if not gs:
            if verbose==e: print(f"  {t-e:+.2f} -")
            continue
        big=max(gs,key=len); bot=Y0+(big[-1]+1)/ny*(Y1-Y0); top=Y0+big[0]/ny*(Y1-Y0)
        hist=[h for h in hist if t-h[0]<=P["WIN"]]
        if verbose==e: print(f"  {t-e:+.2f} moving {top:.3f}-{bot:.3f} rows {len(big)}")
        if fired is None and bot>=P["TAPY"] and any(h[1]<=bot-P["DROP"] for h in hist): fired=round(t-e,3)
        hist.append((t,bot))
    return fired
print([run(e) for e in evs])
