"""Makes a copy of the dartscribe dart network for 640 px instead of 1280 px input: python shrink.py darts.onnx darts640.onnx

The weights stay the same. Only the fixed shapes and the anchor grid are rebuilt, so that a part of the picture can
be looked at in the same scale in a quarter of the time. The result stays under AGPL-3.0."""
import sys
import numpy as np, onnx
from onnx import numpy_helper as h

m = onnx.load(sys.argv[1]); g = m.graph; N = 640
grid = [(s, N // s) for s in (8, 16, 32)]
points = np.concatenate([np.stack(np.meshgrid(np.arange(n) + .5, np.arange(n) + .5), 0).reshape(2, -1) for _, n in grid], 1).astype(np.float32)
strides = np.concatenate([np.full(n * n, s, np.float32) for s, n in grid])[None]
size = {33600: points.shape[1], 1600: (N // 32) ** 2, 40: N // 32}

def fix(t):
    a = h.to_array(t)
    if a.shape == (1, 2, 33600): a = points[None]
    elif a.shape == (1, 33600): a = strides
    elif a.dtype == np.int64 and a.ndim == 1 and a.size >= 3 and any(x in (33600, 1600, 40) for x in a): a = np.array([size.get(int(x), x) for x in a], np.int64)
    else: return
    t.CopyFrom(h.from_array(a, t.name))

for i in g.initializer: fix(i)
for n in g.node:
    for a in n.attribute:
        if n.op_type == 'Constant' and a.name == 'value': fix(a.t)
for d in g.input[0].type.tensor_type.shape.dim[2:]: d.dim_value = N
g.output[0].type.tensor_type.shape.dim[2].dim_value = points.shape[1]
del g.value_info[:]
onnx.checker.check_model(m); onnx.save(m, sys.argv[2])
