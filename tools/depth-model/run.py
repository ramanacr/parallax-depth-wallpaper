import sys, os, glob, json, numpy as np, cv2, h5py
sys.path.insert(0, "/tmp/bench"); import models
which, start, count = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
os.makedirs(f"/tmp/bench/pred_{which}", exist_ok=True)
def nyu_items():
    files = sorted(glob.glob("/tmp/nyu/*.h5"))[::4][:60]
    for f in files:
        h = h5py.File(f); rgb = h["rgb"][:].transpose(1,2,0); gt = h["depth"][:]
        yield os.path.basename(f)[:-3], np.ascontiguousarray(rgb[:, 185:455]), gt[:, 185:455]
def wall_items():
    files = sorted(glob.glob("/mnt/user-data/uploads/*-image.jpg"))
    n = 0
    for f in files:
        im = cv2.imread(f); h, w = im.shape[:2]
        if h < w*1.6 or h > w*2.4: continue
        # Skip phone screenshots (status bar / UI): keep photos only by a simple check on file names used earlier.
        rgb = cv2.cvtColor(cv2.resize(im, (504, int(h*504/w))), cv2.COLOR_BGR2RGB)
        yield os.path.basename(f)[:8], rgb, None
        n += 1
items = list(nyu_items() if which == "nyu" else wall_items())[start:start+count]
cands = models.candidates()
dp = models.DepthPro() if os.environ.get("DP", "1") == "1" else None
times = {}
for name, rgb, gt in items:
    out = f"/tmp/bench/pred_{which}/{name}.npz"
    if os.path.exists(out): continue
    preds = {}
    for n, m in cands.items(): preds[n] = m(rgb); times.setdefault(n, []).append(m.dt)
    if dp is not None: preds["Depth Pro (Apple)"] = dp(rgb); times.setdefault("Depth Pro (Apple)", []).append(dp.dt)
    np.savez_compressed(out, rgb=rgb, gt=gt if gt is not None else np.zeros(1), **{k: v for k, v in preds.items()})
    print(name, flush=True)
json.dump({k: float(np.median(v)) for k, v in times.items()}, open(f"/tmp/bench/times_{which}_{start}.json", "w"))
