import numpy as np, re, sys
rows=[l.rstrip('\n').split('\t') for l in open('f2.tsv')][1:]
T=np.array([float(r[0]) for r in rows]); TOP=np.array([[int(r[1+2*k]) for k in range(4)] for r in rows])
o=np.argsort(T); T=T[o]; TOP=TOP[o]
R=44; ARR=414-R
arr={k:[] for k in range(4)}
for k in range(4):
    seg=[]
    def close(seg):
        if len(seg)>=4:
            t=np.array([s[0] for s in seg]); y=np.array([s[1] for s in seg]); a,b=np.polyfit(t,y,1)
            if a>150: arr[k].append(((ARR-b)/a, a))
    for t,y in zip(T,TOP[:,k]):
        if y<0: close(seg); seg=[]; continue
        if seg and y < seg[-1][1]-15: close(seg); seg=[]
        seg.append((t,y))
    close(seg)
off = 3.496 - 59.283
taps=[]
for l in open('/home/idea/fisch-macro/tune/live_word.log'):
    m=re.search(r'11:15:(\d\d\.\d+) D/FischReel.*rhythm tap lanes=([\d,]+)',l)
    if m and float(m[1])<23:
        for ln in m[2].split(','): taps.append((float(m[1])-off, int(ln)))
speeds=[a for k in arr for _,a in arr[k]]
print('notes per lane',{k:len(v) for k,v in arr.items()},'speed px/s (half-res) median',round(float(np.median(speeds))))
first=[];second=[];info=[]
for k in range(4):
    lt=sorted(t for t,ln in taps if ln==k)
    for ta,_ in arr[k]:
        near=[t-ta for t in lt if -0.25<t-ta<0.35]
        if near: first.append(near[0]*1000); info.append((ta,k,near))
        if len(near)>1: second.append(near[1]*1000)
print('1st tap minus arrival (ms): median %.0f  p10 %.0f  p90 %.0f  n=%d'%(np.median(first),np.percentile(first,10),np.percentile(first,90),len(first)))
print('2nd tap minus arrival (ms): median %.0f  n=%d'%(np.median(second),len(second)))
print('first deltas:',sorted(int(x) for x in first))
import pickle; pickle.dump((arr,taps,info),open('arr.pkl','wb'))
