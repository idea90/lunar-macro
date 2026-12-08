"""Python twin of BallWatch.kt on tune/oppressor/frames/ball_*.bin. Usage: ball_sim.py name ev1 ev2 ... [--from a --to b] [-v ev]"""
import numpy as np, struct, sys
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
P=dict(MX=0,MDX=0.08,TAIL=1,WIDECONN=0,MAXBG=0,MINSTEP=0.005,K=3,MAXSTEP=0.08,WMODE=0,MAXRW=30,MAXW=65,SKY=0.45,LOST=0.3,STARTTOP=0.5,DX=0.10,MAXC=45,DARKER=45,DARK=70,RATE=0.1,MINC=3,MINR=6,TAPY=0.60,DROP=0.10,WIN=0.4)
for kv in __import__("os").environ.get("BP","").split(","):
    if "=" in kv: k,v=kv.split("="); P[k]=float(v)
def groups(m):
    raw=m.sum(1); rn=raw.copy(); rn[rn>P["MAXC"]]=0
    out=[]; start=None; last=-10
    for j in range(ny):
        if rn[j]<P["MINC"] and not (P["WIDECONN"] and raw[j]>P["MAXC"]): continue
        if j-last>3:
            if start is not None: out.append((start,last))
            start=j
        last=j
    if start is not None: out.append((start,last))
    res=[]
    for a,b in out:
        if b-a+1<P["MINR"]: continue
        cols=np.where(m[a:b+1].sum(0)>0)[0]
        if P["WMODE"]==0 and len(cols) and cols.max()-cols.min()+1>P["MAXW"]: continue
        if P["WMODE"]==1 and np.median(rn[a:b+1])>P["MAXRW"]: continue
        if P["WMODE"]==3:
            k=b
            while k>=a and raw[k]<=P["MAXRW"]: k-=1
            if b-k<P["TAIL"]: continue
        if P["WMODE"]==2:
            lo=[rn[j] for j in range(a,b+1) if Y0+j/ny*(Y1-Y0)>P["SKY"]]
            if np.median(lo if lo else rn[a:b+1])>P["MAXRW"]: continue
        k=b
        while k>a and raw[k-1]<=P["MAXRW"] and b-k<12: k-=1
        tc=np.where(m[k:b+1].sum(0)>0)[0]
        tx=X0+(tc.mean()+.5)/nx*(X1-X0) if len(tc) else -1
        if P["MX"]>0 and abs(tx-P["MX"])>P["MDX"]: continue
        res.append((Y0+a/ny*(Y1-Y0), Y0+(b+1)/ny*(Y1-Y0), tx))
    return res
def run(e):
    bg=None; hist=[]; fired=None
    for t,g in F:
        if not (e+fr<=t<=e+to): continue
        if bg is None: bg=g.copy(); continue
        dd=bg-g; dd=dd-np.median(dd)
        m=(dd>P["DARKER"])&(g<P["DARK"])
        if P["MAXBG"]: np.maximum(bg,g,out=bg)
        else: bg[~m]+=P["RATE"]*(g[~m]-bg[~m])
        gs=[q for q in groups(m) if q[0]<=P["SKY"]]
        if not gs:
            if verbose==e: print(f"  {t-e:+.2f} -")
            continue
        bot=max(q[1] for q in gs); bx=[q[2] for q in gs if q[1]==bot][0]
        hist=[h for h in hist if t-h[0]<=P["WIN"]]
        if verbose==e: print(f"  {t-e:+.2f} bottom {bot:.3f} x {bx:.3f}")
        seq=[h[1] for h in hist[-int(P["K"]):]]+[bot]
        smooth=len(seq)>int(P["K"]) and all(P["MINSTEP"]<=b2-b1<=P["MAXSTEP"] for b1,b2 in zip(seq,seq[1:]))
        if fired is None and bot>=P["TAPY"] and smooth and any(h[1]<=bot-P["DROP"] for h in hist): fired=round(t-e,3)
        hist.append((t,bot))
    return fired
print([run(e) for e in evs])
