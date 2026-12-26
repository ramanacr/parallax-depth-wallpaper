# Depth model benchmark (December 2026)

Why the app uses **Depth Anything V2 Small**. The iPhone's own depth model is not published, so
Apple's open model **Depth Pro** (apple/DepthPro-hf, research licence, about 1 GB of weights, too
large for a phone) was used as the "Apple quality" reference. It was used here for benchmarking only
and is not shipped.

Candidates were small enough to run on a phone and free to ship:

| Model | Licence | File | Input |
|---|---|---|---|
| MiDaS v2.1 small (used up to 2.3) | MIT | 66 MB float32 | 256×256 |
| Depth Anything V2 Small | Apache-2.0 | 51 MB float16 | 364×364 |
| Depth Anything 3 Small (litert-community build) | Apache-2.0 | 55 MB float16 | 504×896 |

All models ran as TFLite on CPU except Depth Pro (PyTorch). Images were cropped to phone shape (9:16).
Predictions were aligned to the reference with a least-squares scale and shift in inverse depth
(the usual protocol for models that predict relative depth).

## 1. Measured depth: NYU Depth V2 test images (60 indoor photos, laser depth)

| Model | AbsRel ↓ | δ<1.25 ↑ | Time, 2 CPU cores |
|---|---|---|---|
| Apple Depth Pro (reference) | 0.047 | 97.0% | 15.7 s |
| **Depth Anything V2 Small** | **0.057** | **96.1%** | **0.19 s** |
| Depth Anything 3 Small | 0.070 | 94.8% | 0.98 s |
| MiDaS v2.1 small | 0.094 | 91.1% | 0.05 s |

## 2. The user's wallpapers (18 photos and artworks), compared with Depth Pro

| Model | Same near/far order as Depth Pro (median Spearman ρ) | Depth Pro's strongest edges also found |
|---|---|---|
| **Depth Anything V2 Small** | **0.83** | 44% |
| Depth Anything 3 Small | 0.82 | 46% |
| MiDaS v2.1 small | 0.75 | 35% |

On abstract pictures (waves, gradients, galaxies) there is no real near or far and every model,
Depth Pro included, gives fairly arbitrary depth; those pull the averages down for all.

## Choice

Depth Anything V2 Small: the most accurate phone-sized model on measured depth (just behind
Depth Pro), as good as any on the wallpapers, five times faster than Depth Anything 3 Small, and
Apache-2.0. Converted with litert-torch (output correlation 0.99999998 with the PyTorch model).
