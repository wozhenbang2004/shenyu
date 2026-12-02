import argparse
import datetime
import hashlib
import json
import os
from pathlib import Path
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument("--id", required=True)
parser.add_argument("--source", required=True)
parser.add_argument("--state", choices=("base", "candidate"), default="candidate")
parser.add_argument("--output", required=True)
parser.add_argument("--verify-only", action="store_true")
args = parser.parse_args()
bundle = Path(__file__).resolve().parent
manifest = json.loads((bundle / "manifest.json").read_text())
entry = manifest["candidates"][args.id]
source = Path(args.source).resolve()
report_path = Path(args.output).resolve()
report_path.parent.mkdir(parents=True, exist_ok=True)
report = {"candidate_id": args.id, "state": args.state, "source": str(source),
          "base_sha": entry["base_sha"], "candidate_head_sha": entry["head_sha"],
          "candidate_tree": entry["candidate_tree"], "base_tree": entry["base_tree"],
          "timestamp_utc": datetime.datetime.now(datetime.timezone.utc).isoformat(),
          "workflow_commit": os.environ.get("GITHUB_SHA"), "run_id": os.environ.get("GITHUB_RUN_ID"),
          "run_attempt": os.environ.get("GITHUB_RUN_ATTEMPT"), "verify_only": args.verify_only}

def git(*arguments):
    return subprocess.check_output(["git"] + list(arguments), cwd=str(source), text=True).strip()

try:
    report["actual_checkout_sha"] = git("rev-parse", "HEAD")
    if report["actual_checkout_sha"] != entry["base_sha"]:
        raise RuntimeError("checkout does not match the upstream base SHA")
    subprocess.check_call(["git", "diff", "--exit-code"], cwd=str(source))
    if not args.verify_only:
        subprocess.check_call(["git", "diff", "--cached", "--exit-code"], cwd=str(source))
        if args.state == "candidate":
            patch = bundle / entry["patch"]
            report["patch_sha256"] = hashlib.sha256(patch.read_bytes()).hexdigest()
            if report["patch_sha256"] != entry["patch_sha256"]:
                raise RuntimeError("patch SHA256 does not match the manifest")
            subprocess.check_call(["git", "apply", "--index", str(patch)], cwd=str(source))
    report["actual_tree"] = git("write-tree")
    expected = entry["candidate_tree"] if args.state == "candidate" else entry["base_tree"]
    if report["actual_tree"] != expected:
        raise RuntimeError("source tree mismatch: expected " + expected + ", got " + report["actual_tree"])
    report["status"] = "verified"
except Exception as error:
    report["status"] = "failed"
    report["error"] = str(error)
    raise
finally:
    report_path.write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2), flush=True)
