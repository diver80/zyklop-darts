import json,sys,time,random,math,numpy as np,cv2,torch,torch.nn.functional as F
from torch.utils.data import Dataset,DataLoader
from tipnet import TipNet
cv2.setNumThreads(0); S=512
ORDER=[20,1,18,4,13,6,10,15,2,17,3,19,7,16,8,11,14,9,12,5]
def score(p):
    r=math.hypot(*p)
    if r<=7: return (25,2)
    if r<=17: return (25,1)
    if r>170: return (0,0)
    return (ORDER[round(math.degrees(math.atan2(p[0],-p[1]))/18)%20],2 if r>=160 else 3 if 97<=r<=107 else 1)
def split(idx):
    val={'3982529b','66cafb7c','73ff4627','af4b2f91','bdb90b7c','c1b1438a'}; return [x for x in idx if x['session'][:8] not in val],[x for x in idx if x['session'][:8] in val],val
def recolor(im,mask,rng):
    h=cv2.cvtColor(im,cv2.COLOR_BGR2HSV).astype(np.float32); h[...,0]=(h[...,0]+rng.uniform(0,180))%180; h[...,1]=np.clip(h[...,1]*rng.uniform(0,1.6)+rng.choice([0,0,90]),0,255); h[...,2]=np.clip(h[...,2]*rng.uniform(.25,1.3),0,255)
    c=cv2.cvtColor(h.astype(np.uint8),cv2.COLOR_HSV2BGR).astype(np.float32); return im*(1-mask)+c*mask
class Pairs(Dataset):
    def __init__(s,idx,train): s.t=train; s.it=[(x,n) for x in idx for n in range(1,len(x['frames']))]
    def __len__(s): return len(s.it)
    def __getitem__(s,i):
        x,n=s.it[i]; rng=np.random.default_rng() if s.t else None
        a=cv2.imread(x['frames'][n]); b=cv2.imread(x['frames'][n-1]); tips=[x['tips'][n-1]]; z=a.shape[0]
        if s.t:
            u=rng.random()
            if u<.06: b=a.copy(); tips=[]
            elif u<.12: a,b=b,a; tips=[]
            elif u<.2 and n>1: b=cv2.imread(x['frames'][n-2]); tips=[x['tips'][n-2],x['tips'][n-1]]
        k=S/(z*1.4/1.75); ang=0; fl=1; px=py=0; tx=ty=0
        if s.t: k*=rng.uniform(.8,1.2); ang=rng.uniform(-35,35); fl=rng.choice([1,-1]); px,py=rng.uniform(-3e-4,3e-4,2); tx,ty=rng.uniform(-25,25,2)
        c,d=math.cos(math.radians(ang))*k,math.sin(math.radians(ang))*k
        T=np.array([[1,0,S/2+tx],[0,1,S/2+ty],[0,0,1]])@np.array([[1,0,0],[0,1,0],[px,py,1]])@np.array([[c*fl,-d,0],[d*fl,c,0],[0,0,1.]])@np.array([[1,0,-z/2],[0,1,-z/2],[0,0,1]])
        Tb=T
        if s.t and rng.random()<.5: Tb=np.array([[1,0,rng.uniform(-1,1)],[0,1,rng.uniform(-1,1)],[0,0,1]])@T
        a=cv2.warpPerspective(a,T,(S,S),flags=cv2.INTER_LINEAR,borderValue=(114,)*3).astype(np.float32); b=cv2.warpPerspective(b,Tb,(S,S),flags=cv2.INTER_LINEAR,borderValue=(114,)*3).astype(np.float32)
        if s.t:
            if tips and rng.random()<.6:
                m=(np.abs(a-b).max(2)>22).astype(np.uint8); m=cv2.morphologyEx(m,cv2.MORPH_CLOSE,np.ones((5,5),np.uint8)); m=cv2.GaussianBlur(m.astype(np.float32),(5,5),0)[...,None]; a=recolor(a,m,rng)
            if rng.random()<.35:
                seed=int(rng.integers(1<<30)); one=np.ones((S,S,1),np.float32)*rng.uniform(.2,.8); a=recolor(a,one,np.random.default_rng(seed)); b=recolor(b,one,np.random.default_rng(seed))
            g=rng.uniform(.6,1.5); q=rng.uniform(.65,1.3,1)*rng.uniform(.92,1.08,3); a=255*np.clip(a*q/255,0,1)**g; b=255*np.clip(b*q*rng.uniform(.94,1.06)/255,0,1)**g
            if rng.random()<.3: w=rng.uniform(.4,1.3); a=cv2.GaussianBlur(a,(0,0),w); b=cv2.GaussianBlur(b,(0,0),w)
            sd=rng.uniform(0,6); a=a+rng.normal(0,1,a.shape).astype(np.float32)*sd; b=b+rng.normal(0,1,b.shape).astype(np.float32)*sd
        a=np.clip(a,0,255)[...,::-1]/255; b=np.clip(b,0,255)[...,::-1]/255
        X=np.concatenate([a,a-b],2).transpose(2,0,1).astype(np.float32); G=S//4; heat=np.zeros((G,G),np.float32); off=np.zeros((2,G,G),np.float32); w=np.zeros((G,G),np.float32)
        if tips:
            q=cv2.perspectiveTransform(np.array(tips,np.float64)[None],T)[0]/4; yy,xx=np.mgrid[0:G,0:G]
            for (u,v) in q:
                if not(0<=u<G and 0<=v<G): continue
                e=np.exp(-((xx+.5-u)**2+(yy+.5-v)**2)/(2*1.3**2)); heat=np.maximum(heat,e); m=e>.3; off[0][m]=(u-xx-.5)[m]; off[1][m]=(v-yy-.5)[m]; w[m]=e[m]; heat[int(v),int(u)]=1
        return X,heat.astype(np.float32),off,w,T.astype(np.float64),i
def loss(o,h,off,w):
    p=o[:,0].clamp(1e-4,1-1e-4); pos=(h==1).float(); n=pos.sum().clamp(min=1)
    l=-(pos*(1-p)**2*p.log()+(1-pos)*(1-h)**4*p**2*(1-p).log()).sum()/n
    return l+ (w[:,None]*(o[:,1:]-off).abs()).sum()/w.sum().clamp(min=1)
def decode(o):
    """Best tip of one output: peak cell, refined by the weighted offsets around it."""
    h=o[0]; i=int(h.argmax()); G=h.shape[1]; y,x=divmod(i,G); ys=slice(max(0,y-1),y+2); xs=slice(max(0,x-1),x+2); yy,xx=np.mgrid[ys,xs]; w=h[ys,xs]
    return 4*((xx+.5+o[1][ys,xs])*w).sum()/w.sum(),4*((yy+.5+o[2][ys,xs])*w).sum()/w.sum(),float(h[y,x])
def evaluate(m,dl,ds,dev):
    m.eval(); res=[]
    with torch.no_grad():
        for X,_,_,_,T,i in dl:
            o=m(X.to(dev)).float().cpu().numpy()
            for k in range(len(o)):
                x,n=ds.it[int(i[k])]; u,v,c=decode(o[k]); B=np.linalg.inv(T[k].numpy()@np.array(x['M'])); p=B@[u,v,1]; p=p[:2]/p[2]; t=x['board'][n-1]
                if math.hypot(*t)>225: continue
                res.append(('handy' if 'iphone' in x['cam'] else 'webcam',math.dist(p,t),score(p)==tuple(x['hits'][n-1]),c))
    return res
def report(r):
    out=[]
    for g in ('handy','webcam'):
        q=[x for x in r if x[0]==g]; e=sorted(x[1] for x in q)
        if q: out.append(f"{g} {sum(x[2] for x in q)}/{len(q)}={100*sum(x[2] for x in q)/len(q):.1f}% median {e[len(e)//2]:.2f}mm p90 {e[len(e)*9//10]:.1f}mm")
    return ' | '.join(out)
if __name__=='__main__':
    ep=int(sys.argv[1]); name=sys.argv[2]; idx=json.load(open('index.json')); tr,va,vs=split(idx); dev='mps'; torch.manual_seed(0)
    print('Training',len(tr),'Folgen, Prüfung',len(va),'Folgen aus Sitzungen',sorted(v[:8] for v in vs),flush=True)
    dt,dv=Pairs(tr,True),Pairs(va,False); A=DataLoader(dt,24,True,num_workers=9,persistent_workers=True,drop_last=True); B=DataLoader(dv,32,num_workers=4,persistent_workers=True)
    m=TipNet().to(dev)
    if len(sys.argv)>3: m.load_state_dict(torch.load(sys.argv[3],map_location=dev))
    LR=8e-4 if len(sys.argv)>3 else 1.5e-3
    opt=torch.optim.AdamW(m.parameters(),LR,weight_decay=.02); sch=torch.optim.lr_scheduler.OneCycleLR(opt,LR,total_steps=ep*len(A),pct_start=.1)
    ema=TipNet(False).to(dev); ema.load_state_dict(m.state_dict()); t0=time.time(); best=0; step=0
    for e in range(ep):
        m.train(); tot=0
        for X,h,off,w,_,_ in A:
            l=loss(m(X.to(dev)),h.to(dev),off.to(dev),w.to(dev)); opt.zero_grad(); l.backward(); torch.nn.utils.clip_grad_norm_(m.parameters(),5); opt.step(); sch.step(); step+=1
            k=min(.998,step/(step+20))
            with torch.no_grad():
                for p,q in zip(ema.state_dict().values(),m.state_dict().values()):
                    if p.dtype.is_floating_point: p.lerp_(q,1-k)
                    else: p.copy_(q)
            if step%20==0: tot=.8*tot+.2*l.item() if tot else l.item()
        r=evaluate(ema,B,dv,dev); acc=sum(x[2] for x in r)/len(r); print(f'Runde {e+1}/{ep} {int(time.time()-t0)}s loss {tot:.3f} | {report(r)}',flush=True)
        torch.save(ema.state_dict(),f'{name}_last.pt')
        if acc>=best: best=acc; torch.save(ema.state_dict(),f'{name}.pt')
    print('fertig, bestes',round(100*best,1),flush=True)
