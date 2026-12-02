import re,sys,statistics as st
log=sys.argv[1]; rows=[];reel=-1
for line in open(log):
    if 'reel (profile' in line: reel+=1
    m=re.search(r'(\d\d):(\d\d):(\d\d\.\d+) D/FischReel.*fish=([\d.]+).*bar=([\d.]+) w=([\d.]+) vel=([-\d.]+) e=([-\d.]+) hold=(\w+)',line)
    if m and reel>=0:
        rows.append(dict(r=reel,t=int(m[1])*3600+int(m[2])*60+float(m[3]),fish=float(m[4]),bar=float(m[5]),w=float(m[6]),vel=float(m[7]),e=float(m[8]),hold=m[9]=='true'))
for k in range(reel+1):
    R=[x for x in rows if x['r']==k and x['w']<0.2]
    if len(R)<10: print('reel',k,'too short',len(R)); continue
    dur=R[-1]['t']-R[0]['t']
    inside=sum(abs(x['fish']-x['bar'])<x['w']/2 for x in R)/len(R)
    sw=sum(R[i]['hold']!=R[i-1]['hold'] for i in range(1,len(R)))
    fishmove=max(x['fish'] for x in R)-min(x['fish'] for x in R)
    print(f"reel{k}: {dur:.1f}s inside={inside:.0%} switches={sw/dur:.1f}/s |err| mean={st.mean(abs(x['fish']-x['bar']) for x in R):.4f} med={st.median(abs(x['e']) for x in R):.4f} fish range={fishmove:.3f} barw={st.median(x['w'] for x in R):.3f}")
    if '-v' in sys.argv:
        t0=R[0]['t']
        for x in R[::5]:
            col=int((x['bar']-0.323)/0.354*60); f=int((x['fish']-0.323)/0.354*60)
            ln=[' ']*61
            for i in range(max(0,col-10),min(61,col+11)): ln[i]='-'
            ln[max(0,min(60,f))]='F'
            print(f"{x['t']-t0:5.2f} {'H' if x['hold'] else '.'} v={x['vel']:+.3f} e={x['e']:+.3f} |{''.join(ln)}|")
