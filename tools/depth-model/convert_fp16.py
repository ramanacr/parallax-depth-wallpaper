import torch, numpy as np
import litert_torch
from litert_torch.generative.quantize import quant_recipes
from litert_torch.quantize import quant_config
from transformers import AutoModelForDepthEstimation
S = 364
m = AutoModelForDepthEstimation.from_pretrained("depth-anything/Depth-Anything-V2-Small-hf").eval()
class Wrap(torch.nn.Module):
    def __init__(s, m): super().__init__(); s.m = m
    def forward(s, x): return s.m(pixel_values=x.permute(0, 3, 1, 2)).predicted_depth
w = Wrap(m).eval(); x = torch.randn(1, S, S, 3)
with torch.no_grad(): ref = w(x).numpy()
qc = quant_recipes.full_fp16_recipe()
edge = litert_torch.convert(w, (x,), quant_config=qc)
edge.export("dav2_small_f16.tflite")
out = edge(x.numpy()); print("max abs diff f16", np.abs(out - ref).max(), "corr", np.corrcoef(out.ravel(), ref.ravel())[0,1])
