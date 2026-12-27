import numpy as np, cv2, time, torch
from ai_edge_litert.interpreter import Interpreter
MEAN, STD = np.array([0.485,0.456,0.406]), np.array([0.229,0.224,0.225])
def _norm(rgb, w, h): return ((cv2.resize(rgb, (w, h), interpolation=cv2.INTER_AREA)/255.0 - MEAN)/STD).astype(np.float32)
class TFL:
    def __init__(s, path, w, h, nchw=False, kind="disp"):
        s.it = Interpreter(model_path=path, num_threads=2); s.it.allocate_tensors()
        s.w, s.h, s.nchw, s.kind = w, h, nchw, kind
    def __call__(s, rgb):
        x = _norm(rgb, s.w, s.h)
        x = x.transpose(2,0,1)[None] if s.nchw else x[None]
        s.it.set_tensor(s.it.get_input_details()[0]['index'], x); t = time.time(); s.it.invoke(); s.dt = time.time()-t
        out = np.squeeze(s.it.get_tensor(s.it.get_output_details()[0]['index'])).astype(np.float32)
        return cv2.resize(out, (rgb.shape[1], rgb.shape[0]), interpolation=cv2.INTER_LINEAR)
class DepthPro:
    kind = "depth"
    def __init__(s):
        from transformers import DepthProForDepthEstimation, DepthProImageProcessorFast
        s.proc = DepthProImageProcessorFast.from_pretrained("apple/DepthPro-hf")
        s.m = DepthProForDepthEstimation.from_pretrained("apple/DepthPro-hf").eval()
    def __call__(s, rgb):
        inp = s.proc(images=rgb, return_tensors="pt"); t = time.time()
        with torch.no_grad(): out = s.m(**inp)
        s.dt = time.time()-t
        pp = s.proc.post_process_depth_estimation(out, target_sizes=[(rgb.shape[0], rgb.shape[1])])
        return pp[0]["predicted_depth"].numpy().astype(np.float32)
def candidates():
    return {
        "MiDaS small (current)": TFL("models/midas_v21_small_256.tflite", 256, 256, kind="disp"),
        "Depth Anything V2 Small": TFL("models/depth_anything_v2_small_364_fp16.tflite", 364, 364, kind="disp"),
        "Depth Anything 3 Small": TFL("models/da3_small_gpu_fp16.tflite", 504, 896, nchw=True, kind="auto"),
    }
