"""Compare replay taps (replay_taps.tsv) with the real round: old taps from the macro log, rating events from judge.tsv."""
import numpy as np, pickle
arr,taps,info=pickle.load(open('arr.pkl','rb'))
new=[(float(a),int(b)) for a,b in (l.split() for l in open('replay_taps.tsv').read().split('\n')[1:] if l.strip())]
J=sorted((float(a),int(b),int(c),int(d)) for a,b,c,d in (l.split('\t') for l in open('judge.tsv') if not l.startswith('nan')))
def cls(t,g,o):
    m=max(t,g,o); return None if m<300 else ('SICK' if m==t else 'Good' if m==g else 'Bad')
events=[];prev=None
for t,a,b,c in J:
    k=cls(a,b,c)
    if k and k!=prev: events.append((t,k))
    prev=k
old=sorted(taps); diffs=[]; unmatched=[]
for t,k in events:
    b=[(tt,ln) for tt,ln in old if t-0.3<tt<t]
    if not b: continue
    tt,ln=b[-1]
    cand=[nt for nt,nl in new if nl==ln and abs(nt-tt)<0.25]
    if cand:
        d=min(cand,key=lambda x:abs(x-tt))
        if k=='SICK': diffs.append((tt-d)*1000)
    else: unmatched.append((round(tt,3),ln,k))
diffs=np.array(diffs)
print('SICK old tap minus new tap (ms): median %.0f, IQR %.0f..%.0f, n=%d'%(np.median(diffs),np.percentile(diffs,25),np.percentile(diffs,75),len(diffs)))
print('judged old taps with no new tap nearby:',unmatched)
s=sorted(new,key=lambda x:(x[1],x[0]))
print('new taps <120 ms apart in one lane:',[(a,l) for (a,l),(b,m) in zip(s,s[1:]) if l==m and b-a<0.12])
print('new taps with no old tap within 300 ms:',[(round(nt,3),nl) for nt,nl in new if not any(ol==nl and abs(ot-nt)<0.3 for ot,ol in old)])
print('counts: new taps',len(new),' old taps',len(old),' rating events',len(events))
