import torch,torch.nn as nn,torch.nn.functional as F,torchvision
class TipNet(nn.Module):
    """Input: picture after the throw and its difference to the picture before (6 channels). Output at stride 4: tip heat, dx, dy."""
    def __init__(s,pre=True):
        super().__init__(); f=torchvision.models.mobilenet_v3_large(weights='IMAGENET1K_V2' if pre else None).features
        c=f[0][0]; n=nn.Conv2d(6,c.out_channels,3,2,1,bias=False); n.weight.data=torch.cat([c.weight.data,c.weight.data],1)*.7; f[0][0]=n
        s.a,s.b,s.c,s.d=f[:4],f[4:7],f[7:13],f[13:16]
        def side(i): return nn.Sequential(nn.Conv2d(i,64,1,bias=False),nn.BatchNorm2d(64))
        def mix(): return nn.Sequential(nn.Conv2d(64,64,3,1,1,bias=False),nn.BatchNorm2d(64),nn.Hardswish())
        s.la,s.lb,s.lc,s.ld=side(24),side(40),side(112),side(160); s.mc,s.mb,s.ma=mix(),mix(),mix()
        s.head=nn.Sequential(mix(),nn.Conv2d(64,3,1)); s.head[1].bias.data=torch.tensor([-5.,0,0])
        s.register_buffer('mean',torch.tensor([.485,.456,.406,0,0,0]).view(1,6,1,1)); s.register_buffer('std',torch.tensor([.229,.224,.225,.229,.224,.225]).view(1,6,1,1))
    def forward(s,x):
        x=(x-s.mean)/s.std; a=s.a(x);b=s.b(a);c=s.c(b);d=s.d(c); up=lambda t:F.interpolate(t,scale_factor=2.,mode='nearest')
        y=s.mc(up(s.ld(d))+s.lc(c)); y=s.mb(up(y)+s.lb(b)); y=s.ma(up(y)+s.la(a)); o=s.head(y)
        return torch.cat([o[:,:1].sigmoid(),o[:,1:]],1)
