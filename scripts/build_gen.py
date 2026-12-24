import json,os,re,sys
from collections import Counter
J=sys.argv[1]; TITLE=sys.argv[2]; OUT=sys.argv[3]; BASE=sys.argv[4]
d=json.load(open(J,encoding="utf-8")); T=d["tracks"]
print(d["header"]["bpm"] if "bpm" in d["header"] else "", round(d["duration"],1))
for i,t in enumerate(T):
    ns=t["notes"]; m=[n["midi"] for n in ns] or [0]
    print(i,t.get("name"),t.get("instrumentFamily"),"PERC" if t.get("isPercussion") else "",len(ns),min(m),max(m),round(max([n["duration"] for n in ns] or [0]),2))
NAMES=["C","C#","D","D#","E","F","F#","G","G#","A","A#","B"]
nm=lambda m:f"{NAMES[m%12]}{m//12-1}"
LO,HI=int(os.environ.get("LO","36")),int(os.environ.get("HI","96"))
def fold(m):
    while m<LO: m+=12
    while m>HI: m-=12
    return m
import os; SLOW=float(os.environ.get("SLOW","1.05"))  # fator de lentidão do tempo base (1.10 = ~10% mais lento)
CL=45; MING=60
ev=[]
for tr in T:
    if tr.get("isPercussion"): continue
    for n in tr["notes"]: ev.append((n["time"]*1000*SLOW,fold(n["midi"]),n["duration"]*1000*SLOW))
ev.sort()
groups=[]
for e in ev:
    if groups and e[0]-groups[-1][0]<CL: groups[-1][1].append(e)
    else: groups.append([e[0],[e]])
fin=[]
for t,es in groups:
    if fin and t-fin[-1][0]<MING: fin[-1][1].extend(es)
    else: fin.append([t,list(es)])
res=[]
for t,es in fin:
    nt={}
    for _,m,du in es: nt[m]=max(nt.get(m,0),du)
    res.append((t,nt))
# repetições da mesma tecla viram UM segurar contínuo (sem re-apertar)
MERGE=0; MAXSPAN=4000  # MERGE=0 desliga o segurar; ex.: 1000 liga
ko={}; nmerg=0
for gi,(t,nt) in enumerate(res):
    for m in list(nt):
        du=nt[m]
        if MERGE>0 and m in ko:
            si,se=ko[m]
            if t-se<=MERGE and max(se,t+du)-res[si][0]<=MAXSPAN:
                ne=max(se,t+du)
                res[si][1][m]=ne-res[si][0]
                ko[m]=(si,ne)
                del nt[m]; nmerg+=1
                continue
        ko[m]=(gi,t+du)
res=[(t,nt) for t,nt in res if nt]
print("repetições viradas em segurar:",nmerg)
t0=res[0][0]
toks=[]
for i,(t,nt) in enumerate(res):
    ns=sorted(nt.items())
    s=(f"{nm(ns[0][0])}/{max(40,round(ns[0][1]))}" if len(ns)==1 else "["+"".join(f"{nm(m)}/{max(40,round(du))}" for m,du in ns)+"]")
    if i<len(res)-1: s+=f"~{round(res[i+1][0]-t)}"
    toks.append(s)
sheet="\n".join("".join(toks[i:i+8]) for i in range(0,len(toks),8))
nn=sum(len(n) for _,n in res); mx=max(len(n) for _,n in res)
dur=round((res[-1][0]-t0)/1000)
ts=[(t,len(n)) for t,n in res]; j=0;run=0;pk=0
for t,c in ts:
    run+=c
    while ts[j][0]<t-1000: run-=ts[j][1]; j+=1
    pk=max(pk,run)
dens=Counter()
for t,n in res: dens[int(t//10000)]+=len(n)
print("notas",len(ev),"teclas",nn,"grupos",len(res),"max acorde",mx,"pico/s",pk,"dur",dur)
print("teclas por 10s:",[dens[i] for i in range(0,int(dur//10)+1)])
base=open(BASE,encoding="utf-8-sig").read()
m=re.search(r'Sheet := "\n\(\n.*?\n\)"',base,re.S); assert m
out=base[:m.start()]+'Sheet := "\n(\n'+sheet+'\n)"'+base[m.end():]
hdr=re.search(r";  Cifra gerada do.*?;  Final: o ultimo acorde soa a duracao escrita \(v8\.1\)\.\n",out,re.S)
assert hdr
new=(f";  Cifra gerada de {TITLE} (~{dur} s) - motor v8.1 legato (DurFrac 1.0)\n"
     f";  {len(ev)} notas -> {nn} teclas (mesma tecla no mesmo instante vira uma so), {len(res)} grupos, ate {mx} teclas juntas.\n"
     ";  Final: o ultimo acorde soa a duracao escrita (v8.1).\n")
out=out[:hdr.start()]+new+out[hdr.end():]
out=re.sub(r"Piano v8\.1 legato \(.*?\) carregado!",f"Piano v8.1 legato ({TITLE}) carregado!",out)
open(OUT,"w",encoding="utf-8-sig").write(out)
sheetx=re.search(r'Sheet := "\n\(\n(.*?)\n\)"',out,re.S).group(1)
WK="1234567890qwertyuiopasdfghjklzxcvbnm"
def spec(l,sh,o):
    p=12*(o+1)+{"C":0,"D":2,"E":4,"F":5,"G":7,"A":9,"B":11}[l]+sh
    if 21<=p<36: return "1234567890qwert"[p-21]
    if 96<p<=108: return "yuiopasdfghj"[p-97]
    idx=(o-2)*7+"CDEFGAB".index(l)
    if sh and l in "EB": idx+=1
    return WK[idx] if 0<=idx<len(WK) else None
ons=[];tt=0.0
for line in sheetx.split("\n"):
    i=0;n=len(line)
    while i<n:
        c=line[i]
        if c=="~":
            j=i+1;num=""
            while j<n and line[j].isdigit(): num+=line[j];j+=1
            if num: tt+=int(num)
            i=j;continue
        if c=="[":
            j=line.index("]",i); items=re.findall(r'([A-G])(#?)(\d)/(\d+)',line[i+1:j]); i=j+1
        else:
            mm=re.match(r'([A-G])(#?)(\d)/(\d+)',line[i:])
            if not mm: i+=1; continue
            items=[mm.groups()]; i+=len(mm.group(0))
        nts=[(spec(l,s=="#",int(o)),int(dd)) for l,s,o,dd in items]
        nts=[(s,dd) for s,dd in nts if s]
        if nts: ons.append((tt,nts))
notes=[];last={}
for t,nts in ons:
    seen={}
    for s,dd in nts: seen[s]=max(seen.get(s,0),dd)
    for r,dd in seen.items():
        nd={"t":t,"raw":r,"dur":dd,"next":1e12}
        if r in last: last[r]["next"]=t
        last[r]=nd; notes.append(nd)
lastT=ons[-1][0]
for nd in notes:
    if nd["t"]>=lastT and nd["next"]==1e12: h=max(nd["dur"],300)
    else: h=min(max(nd["dur"],40),4000)
    off=nd["t"]+h; off=min(off,nd["next"]-40); off=max(off,nd["t"]+20); off=min(off,nd["next"]-3)
    nd["off"]=off
ev2=[]
for n in notes: ev2+=[(n["t"],1,n["raw"]),(n["off"],-1,n["raw"])]
ev2.sort(key=lambda x:(x[0],x[1]))
# mesmo corte que o script faz quando o acorde não cabe até o próximo grupo (KeyGap=8, ShiftGap=8)
cortadas=0
for i in range(len(ons)-1):
    lim=max(1,1+int((0.7*(ons[i+1][0]-ons[i][0])-16)//2.5))
    cortadas+=max(0,len({s for s,_ in ons[i][1]})-lim)
held=set();mxh=0;rep=0
for t,dd,k in ev2:
    if dd==1:
        if k in held: rep+=1
        held.add(k)
    else: held.discard(k)
    mxh=max(mxh,len(held))
print("sim: max teclas seguradas",mxh,"| re-apertadas presas",rep,"| notas >2s",sum(1 for n in notes if n["off"]-n["t"]>2000))
print("confirmadas",len(notes)-cortadas,"| presas",len(held)+rep)
