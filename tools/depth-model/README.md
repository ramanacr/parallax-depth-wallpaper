# Depth model tools

How the app's depth model was made and chosen (see `docs/DEPTH_BENCHMARK.md`).

- `convert_fp16.py`: Depth Anything V2 Small (Hugging Face) to TFLite fp16, 364×364, with `litert-torch`.
- `convert_f32.py`: the same in float32, used to check the fp16 output.
- `models.py`, `run.py`, `metrics.py`: the benchmark. Put the model files in `models/`, NYU Depth V2
  test samples (`sayakpaul/nyu_depth_v2`, h5) in `/tmp/nyu`, and portrait photos where `run.py` looks.
  Depth Pro (`apple/DepthPro-hf`) is the reference only and is research-licensed: never ship it.

Needs: torch, transformers, litert-torch, ai-edge-litert, h5py, opencv-python-headless, scipy.
