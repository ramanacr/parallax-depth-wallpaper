import torch, numpy as np, time
import litert_torch as ai_edge_torch
from transformers import AutoModelForDepthEstimation
S = 364
m = AutoModelForDepthEstimation.from_pretrained("depth-anything/Depth-Anything-V2-Small-hf").eval()
class Wrap(torch.nn.Module):
    def __init__(s, m): super().__init__(); s.m = m
    def forward(s, x):  # x: [1,S,S,3] ImageNet-normalised
        return s.m(pixel_values=x.permute(0, 3, 1, 2)).predicted_depth  # [1,S,S], larger = nearer
w = Wrap(m).eval()
x = torch.randn(1, S, S, 3)
with torch.no_grad(): ref = w(x).numpy()
t = time.time()
edge = ai_edge_torch.convert(w, (x,))
edge.export("dav2_small_f32.tflite"); print("f32 done", time.time()-t)
out = edge(x.numpy()); print("max abs diff f32", np.abs(out - ref).max(), "ref range", ref.min(), ref.max())
