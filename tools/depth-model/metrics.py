import glob, json, numpy as np, cv2
KEEP = "15279928 3403c5e8 36060360 3cf306b6 3e3b74f9 3f52c56d 40f08db2 43e6c1a5 462877a7 67602a76 87ec8e8c 885013fa 9e2c056d a6c72154 c450980d dcc80a96 e28aac64 efcd2cd0".split()
NAMES = ["MiDaS small (current)", "Depth Anything V2 Small", "Depth Anything 3 Small", "Depth Pro (Apple)"]
KIND = {"MiDaS small (current)": "disp", "Depth Anything V2 Small": "disp", "Depth Anything 3 Small": "depth", "Depth Pro (Apple)": "depth"}
def to_disp(p, kind): return p if kind == "disp" else 1.0 / np.maximum(p, 1e-3)
def score(pred, kind, gt, mask, cap):
    x = to_disp(pred, kind)[mask].astype(np.float64); y = 1.0 / gt[mask]
    A = np.stack([x, np.ones_like(x)], 1); s, t = np.linalg.lstsq(A, y, rcond=None)[0]
    d = 1.0 / np.clip(s * x + t, 1.0 / cap, None); g = gt[mask]
    absrel = np.mean(np.abs(d - g) / g); delta = np.mean(np.maximum(d / g, g / d) < 1.25)
    return absrel, delta
def edges(dmap):
    v = to_unit(dmap); gx = cv2.Sobel(v, cv2.CV_32F, 1, 0); gy = cv2.Sobel(v, cv2.CV_32F, 0, 1)
    m = np.hypot(gx, gy); return m > np.quantile(m, 0.95)
def to_unit(x): x = x.astype(np.float32); return (x - x.min()) / (np.ptp(x) + 1e-6)
res = {}
# NYU: measured depth
rows = {n: [] for n in NAMES}
for f in sorted(glob.glob("pred_nyu/*.npz")):
    z = np.load(f); gt = z["gt"]; mask = (gt > 0.1) & (gt < 10); mask[:10] = mask[-10:] = False; mask[:, :10] = mask[:, -10:] = False
    for n in NAMES: rows[n].append(score(z[n], KIND[n], gt, mask, 10.0))
res["nyu"] = {n: (float(np.mean([r[0] for r in v])), float(np.mean([r[1] for r in v]))) for n, v in rows.items()}
# Wallpapers: Depth Pro as the reference
rows = {n: [] for n in NAMES[:3]}; edge = {n: [] for n in NAMES[:3]}
for k in KEEP:
    z = np.load(f"pred_wall/{k}.npz"); ref = np.clip(z["Depth Pro (Apple)"], 0.05, 200)
    mask = np.ones(ref.shape, bool)
    re = edges(to_disp(ref, "depth"))
    for n in NAMES[:3]:
        rows[n].append(score(z[n], KIND[n], ref, mask, 200.0))
        pe = edges(to_disp(z[n], KIND[n]))
        # Boundary agreement: share of Depth Pro's strongest depth edges that the model also has within 3 px.
        near = cv2.dilate(pe.astype(np.uint8), np.ones((7, 7), np.uint8)) > 0
        edge[n].append(float((near & re).sum() / max(1, re.sum())))
res["wall"] = {n: (float(np.mean([r[0] for r in v])), float(np.mean([r[1] for r in v])), float(np.mean(edge[n]))) for n, v in rows.items()}
t = {}
for f in glob.glob("times_*.json"):
    for k, v in json.load(open(f)).items(): t.setdefault(k, []).append(v)
res["time"] = {k: float(np.median(v)) for k, v in t.items()}
json.dump(res, open("results.json", "w"), indent=1); print(json.dumps(res, indent=1))
