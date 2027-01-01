# u2netp_320.tflite

Finds the main subject in a photo (F-Droid build only; the Play build uses ML Kit).

- **Model:** U²-Net-P, the small U²-Net (Qin et al., 2020), <https://github.com/xuebinqin/U-2-Net>.
- **Licence:** Apache License 2.0, see `u2netp-LICENSE.txt`.
- **Source file:** `u2netp.onnx` from <https://github.com/danielgatis/rembg/releases/tag/v0.0.0>,
  SHA-256 `a4a451aaa9244945d949ccc1d99cede1bfc16b70b508a20a91d46f7dea3161f6`.
- **Changes:** only the final output (`1959`) is kept, the input is fixed at 1×3×320×320 and simplified
  with `onnxsim`, then converted with `onnx2tf` 2.6.9 (float32). Input: 1×320×320×3 ImageNet-normalised
  RGB. Output: 1×320×320×1, 0 = background, 1 = subject.
- **Check:** on four test photos no pixel differs from the ONNX model by more than 0.0001.
- **SHA-256:** `2d55d215322a9bdf367f9a6a6c3f85d3ee6c3501cbe3900887c69d20d45ea655`

To rebuild it:

```bash
python - <<'PY'
import onnx, onnxsim
from onnx.utils import extract_model
extract_model("u2netp.onnx", "d0.onnx", ["input.1"], ["1959"])
model, ok = onnxsim.simplify(onnx.load("d0.onnx"), overwrite_input_shapes={"input.1": [1, 3, 320, 320]})
assert ok
onnx.save(model, "sim.onnx")
PY
onnx2tf -i sim.onnx -o out -b 1 -n   # out/sim_float32.tflite
```
