"""Grey grids (BallWatch's grid) from a 1212x540 video -> tune/oppressor/frames/<name>.bin.
Usage: ball_grid.py video name t0 t1 [t0 t1 ...]   (time ranges in video seconds)"""
import subprocess, struct, sys, numpy as np
X0,X1,Y0,Y1=0.28,0.74,0.06,0.84; NX,NY=139,105
video,name=sys.argv[1],sys.argv[2]; r=[float(a) for a in sys.argv[3:]]
W,H=1212,540
cw=int((X1-X0)*W)//2*2; ch=int((Y1-Y0)*H)//2*2; cx=int(X0*W); cy=int(Y0*H)
out=[]
for a,b in zip(r[::2],r[1::2]):
    ts=subprocess.run(["ffprobe","-v","error","-read_intervals",f"{a}%{b}","-select_streams","v","-show_entries","frame=pts_time","-of","csv=p=0",video],capture_output=True,text=True).stdout.split()
    ts=[float(t) for t in ts if a<=float(t)<=b]
    p=subprocess.Popen(["ffmpeg","-loglevel","error","-threads","1","-ss",str(a),"-i",video,"-t",str(b-a),"-fps_mode","passthrough",
        "-vf",f"crop={cw}:{ch}:{cx}:{cy},scale={NX}:{NY}:flags=area,format=gray","-f","rawvideo","-"],stdout=subprocess.PIPE)
    k=0
    while True:
        buf=p.stdout.read(NX*NY)
        if len(buf)<NX*NY: break
        t=ts[k] if k<len(ts) else (ts[-1] if ts else a)+0.016; k+=1
        out.append((t,buf))
    p.wait()
with open(f"oppressor/frames/{name}.bin","wb") as f:
    f.write(struct.pack(">3i4f",len(out),NX,NY,X0,Y0,X1,Y1))
    for t,b in out: f.write(struct.pack(">d",t)); f.write(b)
print(len(out),"frames")
