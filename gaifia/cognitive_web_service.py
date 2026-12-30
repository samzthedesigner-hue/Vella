"""Render wrapper for the scheduled cognitive-training run."""
from __future__ import annotations
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json, os, subprocess, sys, threading, time
from pathlib import Path

STATE = Path(os.getenv("GAIFIA_STATE_DIR", "/tmp/gaifia-cognitive-state"))
LOCK = threading.Lock()
PROCESS = None
STARTED_AT = time.time()

def launch_training():
    global PROCESS
    with LOCK:
        if PROCESS is not None and PROCESS.poll() is None:
            return
        cmd = [sys.executable, "-m", "gaifia.cognitive_training",
               "--manifest", "curriculum/cognitive_training_v1.json",
               "--state-dir", str(STATE)]
        PROCESS = subprocess.Popen(cmd, stdout=subprocess.DEVNULL,
                                   stderr=subprocess.STDOUT, env=os.environ.copy())

def status_payload():
    report = None
    path = STATE / "cognitive-report.json"
    if path.exists():
        try: report = json.loads(path.read_text(encoding="utf-8"))
        except Exception: report = {"status":"report_unreadable"}
    state = "not_started" if PROCESS is None else (
        "running" if PROCESS.poll() is None else
        ("succeeded" if PROCESS.returncode == 0 else "failed"))
    return {"service":"gaifia-cognitive-training","source_repository":"Vella",
            "source_revision":os.getenv("RENDER_GIT_COMMIT","unknown"),
            "process_status":state,
            "process_exit_code":None if PROCESS is None or PROCESS.poll() is None else PROCESS.returncode,
            "uptime_seconds":round(time.time()-STARTED_AT,1),"report":report}

class Handler(BaseHTTPRequestHandler):
    def send_json(self, code, payload):
        body=json.dumps(payload,sort_keys=True).encode()
        self.send_response(code); self.send_header("Content-Type","application/json")
        self.send_header("Content-Length",str(len(body))); self.end_headers()
        self.wfile.write(body)
    def do_GET(self):
        if self.path in ("/","/healthz"):
            self.send_json(200,{"ok":True,"service":"Gaifia cognitive training","source":"Vella"})
        elif self.path == "/status":
            self.send_json(200,status_payload())
        elif self.path == "/report":
            report=STATE/"cognitive-report.json"
            if report.exists(): self.send_json(200,json.loads(report.read_text(encoding="utf-8")))
            else: self.send_json(202,{"status":"training_not_finished"})
        else: self.send_json(404,{"error":"not_found"})
    def log_message(self,*_): pass

def main():
    threading.Thread(target=launch_training,daemon=True).start()
    ThreadingHTTPServer(("0.0.0.0",int(os.getenv("PORT","10000"))),Handler).serve_forever()

if __name__=="__main__": main()
