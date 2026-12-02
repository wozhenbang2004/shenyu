import argparse
import datetime
import json
from pathlib import Path
import subprocess
import sys

parser = argparse.ArgumentParser()
parser.add_argument("--log", required=True)
parser.add_argument("--cwd", required=True)
parser.add_argument("command", nargs=argparse.REMAINDER)
args = parser.parse_args()
command = args.command[1:] if args.command and args.command[0] == "--" else args.command
if not command:
    parser.error("a command is required")
log_path = Path(args.log).resolve()
log_path.parent.mkdir(parents=True, exist_ok=True)
metadata = {"command": command, "cwd": str(Path(args.cwd).resolve()),
            "started_utc": datetime.datetime.now(datetime.timezone.utc).isoformat()}
code = 1
try:
    with log_path.open("w") as log:
        log.write("Command: " + repr(command) + "\n")
        log.flush()
        process = subprocess.Popen(command, cwd=args.cwd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                   universal_newlines=True, bufsize=1)
        for line in process.stdout:
            sys.stdout.write(line)
            sys.stdout.flush()
            log.write(line)
        code = process.wait()
except Exception as error:
    metadata["error"] = str(error)
    print(str(error), file=sys.stderr)
finally:
    metadata["exit_code"] = code
    metadata["finished_utc"] = datetime.datetime.now(datetime.timezone.utc).isoformat()
    log_path.with_suffix(".json").write_text(json.dumps(metadata, indent=2) + "\n")
sys.exit(code)
