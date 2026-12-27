#!/bin/bash
# Wait for the CI run of a commit; print result and, on failure, the error annotations.
sha=${1:-$(git -C /home/claude/parallax-depth-wallpaper rev-parse HEAD)}
R=ramanacr/parallax-depth-wallpaper
for i in $(seq 1 40); do
  r=$(curl -s "https://api.github.com/repos/$R/actions/runs?head_sha=$sha" | python3 -c "
import json,sys
runs=json.load(sys.stdin).get('workflow_runs',[])
print('%s %s %s' % (runs[0]['status'], runs[0]['conclusion'], runs[0]['id']) if runs else 'none')")
  case "$r" in completed*) break;; esac
  sleep 20
done
echo "run: $r"
case "$r" in *success*) exit 0;; esac
curl -s "https://api.github.com/repos/$R/commits/$sha/check-runs" | python3 -c "
import json,sys
for c in json.load(sys.stdin).get('check_runs',[]): print(c['id'])" | while read id; do
  curl -s "https://api.github.com/repos/$R/check-runs/$id/annotations?per_page=100" | python3 -c "
import json,sys
for a in json.load(sys.stdin): print('-', a.get('message','')[:600])"
done
