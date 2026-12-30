"""Train and evaluate the local-learning cognitive substrate on JSON curriculum."""
from __future__ import annotations
import argparse, hashlib, json, os, platform, sys, time
from pathlib import Path
from .cognition import CognitiveBrain, Experience

def run(manifest: dict, brain: CognitiveBrain | None = None) -> dict:
    brain = brain or CognitiveBrain()
    train = manifest.get("train", [])
    heldout = manifest.get("heldout", [])
    started = time.monotonic()
    for row in train:
        brain.learn(Experience.from_dict(row))
    replayed = brain.consolidate(replay_limit=int(manifest.get("replay_limit", 256)))
    evaluation = brain.evaluate(heldout, top_k=int(manifest.get("top_k", 3)))
    return {"schema_version":"gaifia.cognitive-report.v1",
            "curriculum_id":manifest.get("curriculum_id"),
            "training_examples":len(train),"heldout_examples":len(heldout),
            "replayed_episodes":replayed,"memory":brain.snapshot(),
            "heldout":evaluation,"elapsed_seconds":round(time.monotonic()-started,4)}

def main() -> int:
    parser=argparse.ArgumentParser()
    parser.add_argument("--manifest",required=True)
    parser.add_argument("--state-dir",required=True)
    args=parser.parse_args()
    if sys.platform.startswith("linux"):
        try:
            import resource
            cap=384*1024*1024
            resource.setrlimit(resource.RLIMIT_AS,(cap,cap))
            resource.setrlimit(resource.RLIMIT_CPU,(240,240))
        except (ImportError, OSError, ValueError):
            pass
    raw=Path(args.manifest).read_bytes()
    out=Path(args.state_dir); out.mkdir(parents=True,exist_ok=True)
    checkpoint=out/"brain-state.json"
    resumed=checkpoint.exists()
    brain=CognitiveBrain.load_state(checkpoint) if resumed else CognitiveBrain()
    report=run(json.loads(raw),brain)
    brain.save_state(checkpoint)
    checkpoint_sha=hashlib.sha256(checkpoint.read_bytes()).hexdigest()
    report.update({"source_repository":"Vella",
        "source_revision":os.getenv("GITHUB_SHA") or os.getenv("RENDER_GIT_COMMIT") or "local-unpinned",
        "manifest_sha256":hashlib.sha256(raw).hexdigest(),
        "checkpoint_sha256":checkpoint_sha,"resumed_from_checkpoint":resumed,
        "runtime":{"python":sys.version.split()[0],"platform":platform.platform(),"device":"CPU",
                   "memory_limit_mb":384},
        "status":"completed" if report["heldout"]["all_examples_passed"] else "evaluation_failed"})
    temp=out/"cognitive-report.json.tmp"
    temp.write_text(json.dumps(report,indent=2,sort_keys=True)+"\n",encoding="utf-8")
    temp.replace(out/"cognitive-report.json")
    print(json.dumps({k:report[k] for k in ("status","training_examples","heldout_examples","memory","manifest_sha256","source_revision")},sort_keys=True))
    return 0 if report["heldout"]["all_examples_passed"] else 2

if __name__=="__main__":
    raise SystemExit(main())
