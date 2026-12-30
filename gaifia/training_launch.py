from __future__ import annotations
import argparse, hashlib, json, os, platform, resource, sys, time
from pathlib import Path
from .learning import run_learning

def main() -> int:
    p = argparse.ArgumentParser(description="Run a bounded Gaifia symbolic-learning pilot.")
    p.add_argument("--manifest", required=True)
    p.add_argument("--state-dir", required=True)
    p.add_argument("--max-episodes", type=int, default=3)
    p.add_argument("--max-steps", type=int, default=500000)
    p.add_argument("--max-candidates", type=int, default=10000)
    p.add_argument("--max-records", type=int, default=10000)
    p.add_argument("--max-wall-seconds", type=int, default=240)
    p.add_argument("--max-memory-mb", type=int, default=384)
    args = p.parse_args()
    manifest_path = Path(args.manifest)
    raw = manifest_path.read_bytes()
    manifest = json.loads(raw)
    limits = {"episodes":args.max_episodes,"steps":args.max_steps,"candidates":args.max_candidates,
              "records":args.max_records,"wall_seconds":args.max_wall_seconds}
    if min(limits.values()) <= 0 or args.max_memory_mb <= 0:
        p.error("All resource limits must be positive.")
    # Apply a hard address-space ceiling where supported (Linux runners/Render).
    if sys.platform.startswith("linux"):
        cap = args.max_memory_mb * 1024 * 1024
        try:
            resource.setrlimit(resource.RLIMIT_AS, (cap, cap))
        except (ValueError, OSError):
            pass
    started = time.monotonic()
    report = run_learning(manifest, limits)
    report.update({
        "source_revision": os.getenv("GITHUB_SHA") or os.getenv("RENDER_GIT_COMMIT") or "local-unpinned",
        "source_repository": "Vella",
        "manifest_sha256": hashlib.sha256(raw).hexdigest(),
        "runtime": {"python":sys.version.split()[0],"platform":platform.platform(),"memory_limit_mb":args.max_memory_mb},
        "limits":limits,
        "run_id":os.getenv("GITHUB_RUN_ID") or "render-web-service",
        "status":"completed" if report["episodes_completed"] == min(args.max_episodes,len(manifest["concepts"])) else "partial",
        "wall_elapsed_seconds":round(time.monotonic()-started,4),
    })
    out = Path(args.state_dir)
    out.mkdir(parents=True, exist_ok=True)
    tmp = out / "report.json.tmp"
    tmp.write_text(json.dumps(report, indent=2, sort_keys=True)+"\n", encoding="utf-8")
    tmp.replace(out / "report.json")
    (out / "manifest.sha256").write_text(report["manifest_sha256"]+"\n")
    print(json.dumps({k:report[k] for k in ("status","episodes_completed","steps_used","candidates_evaluated","records_processed","promoted_concepts","heldout_accuracy","all_heldout_passed","source_revision","manifest_sha256")}, sort_keys=True))
    return 0 if report["all_heldout_passed"] else 2

if __name__ == "__main__":
    raise SystemExit(main())
