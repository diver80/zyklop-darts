"""Crops every labelled picture to the board area and stores tips and board map next to it."""
import json,os,sys,cv2,numpy as np,yaml,concurrent.futures as cf
from pathlib import Path
ORDER=[20,1,18,4,13,6,10,15,2,17,3,19,7,16,8,11,14,9,12,5]; SIZE=720; RING=1.75
RAD={'DoubleOuter':170.,'DoubleInner':160.,'TrebleOuter':107.,'TrebleInner':97.}
L=getattr(yaml,'CSafeLoader',yaml.SafeLoader)
def one(d):
    out=[]; y=yaml.load(open(d/'data.yaml'),L); darts=y.get('dart_throws') or []
    for i,t in enumerate(darts):
        if not t.get('hit') or not t['hit'].get('board_position'): darts=darts[:i]; break
    for cam in y['cameras']:
        try:
            src=[];dst=[]
            for c in cam['board_points']['crossings']:
                a,b=c['radial_wire'][7:].split('And'); k=ORDER.index(int(a)); t=np.radians(18*k+9); r=RAD[c['ring_wire']]
                src.append([r*np.sin(t),-r*np.cos(t)]); dst.append([c['position']['x'],c['position']['y']])
            H,_=cv2.findHomography(np.array(src),np.array(dst),cv2.RANSAC,3.0)
        except Exception as e: print('punkte',d,cam['name'],e); continue
        t=np.radians(np.arange(0,360,10)); ring=cv2.perspectiveTransform(np.stack([RING*170*np.sin(t),-RING*170*np.cos(t)],1)[None],H)[0]
        x0,y0=ring.min(0); x1,y1=ring.max(0); s=SIZE/max(x1-x0,y1-y0); cx,cy=(x0+x1)/2,(y0+y1)/2
        A=np.array([[s,0,SIZE/2-s*cx],[0,s,SIZE/2-s*cy],[0,0,1.]])
        frames=[]
        for n in range(len(darts)+1):
            f=d/f"throw-{n}-{cam['name']}.jpg"
            if not f.exists(): break
            im=cv2.imread(str(f)); 
            if im is None: break
            o=f"crops/{d.parent.name[:8]}_{d.name}_{cam['name']}_{n}.jpg"
            cv2.imwrite(o,cv2.warpAffine(im,A[:2],(SIZE,SIZE),flags=cv2.INTER_AREA if s<1 else cv2.INTER_LINEAR,borderValue=(114,114,114)),[cv2.IMWRITE_JPEG_QUALITY,94]); frames.append(o)
        if len(frames)<2: continue
        M=A@H; P=[[t['hit']['board_position']['x']*170,-t['hit']['board_position']['y']*170] for t in darts]
        tips=cv2.perspectiveTransform(np.array(P)[None],M)[0].tolist() if P else []
        out.append(dict(session=d.parent.name,group=d.name,cam=cam['name'],frames=frames,tips=tips,board=P,M=M.tolist(),hits=[[t['hit']['segment'],t['hit']['multiplier']] for t in darts]))
    return out
if __name__=='__main__':
    os.makedirs('crops',exist_ok=True); ds=[p.parent for p in Path('full/throws').glob('*/*/data.yaml')]; import sys
    if len(sys.argv)>1: ds=ds[:int(sys.argv[1])]
    with cf.ProcessPoolExecutor(10) as p: r=[x for l in p.map(one,ds,chunksize=4) for x in l]
    json.dump(r,open('index.json','w')); print(len(ds),'Aufnahmen',len(r),'Folgen',sum(len(x['frames'])-1 for x in r),'Wurfpaare')
