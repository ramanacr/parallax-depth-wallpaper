# Models for Parallax Depth

This branch holds model files the app downloads on request. They are not in the APK.

## depth_anything_v2_small_364_fp16.tflite

- **Model:** Depth Anything V2 Small (Yang et al., 2024), from `depth-anything/Depth-Anything-V2-Small-hf`.
- **Licence:** Apache License 2.0 (see `LICENSE-Depth-Anything-V2-Small`). Copyright the Depth Anything authors.
- **Changes:** converted to TensorFlow Lite with `litert-torch`, weights stored as float16; input fixed at 1×364×364×3 (NHWC, ImageNet-normalised RGB); output 1×364×364 relative inverse depth (larger = nearer). The graph wraps the original model with a channel transpose only.
- **Check:** output correlation 0.99999998 with the float32 PyTorch model on a test photo.
