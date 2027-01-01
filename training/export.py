import sys,torch,numpy as np,onnxruntime as ort
from tipnet import TipNet
m=TipNet(False); m.load_state_dict(torch.load(sys.argv[1],map_location='cpu')); m.eval(); x=torch.rand(1,6,512,512)
torch.onnx.export(m,(x,),sys.argv[2],input_names=['x'],output_names=['y'],opset_version=17,dynamo=False)
a=m(x).detach().numpy(); b=ort.InferenceSession(sys.argv[2]).run(None,{'x':x.numpy()})[0]; print('Abweichung ONNX',abs(a-b).max())
