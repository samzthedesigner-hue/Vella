"""Render web-service wrapper; health/status endpoints remain responsive during training."""
from __future__ import annotations
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json, os, subprocess, sys, threading, time
from pathlib import Path

STATE = Path(os.getenv("GAIFIA_STATE_DIR", "/tmp/gaifia-render-pilot-state"))
LOCK = threading.Lock()
PROCESS = None
STARTED_AT = time.time()

def launch_training():
    global PROCESS
    with LOCK:
        if PROCESS is not None and PROCESS.poll() is None:
            return
        cmd = [sys.executable, "-m", "gaifia.training_launch",
               "--manifest", "curriculum/first_training_pilot.json",
               "--state-dir", str(STATE), "--max-episodes", "3",
               "--max-steps", "500000", "--max-candidates", "10000",
               "--max-records", "10000", "--max-wall-seconds", "240",
               "--max-memory-mb", "384"]
        PROCESS = subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.STDOUT,
                                   env=os.environ.copy())

def status_payload():
    report_path = STATE / "report.json"
    report = None
    if report_path.exists():
        try: report = json.loads(report_path.read_text(encoding="utf-8"))
        except Exception: report = {"status":"report_unreadable"}
    proc_status = "not_started" if PROCESS is None else ("running" if PROCESS.poll() is None else ("succeeded" if PROCESS.returncode == 0 else "failed"))
    return {"service":"gaifia-training-web-service","source_repository":"Vella",
            "source_revision":os.getenv("RENDER_GIT_COMMIT","unknown"),
            "process_status":proc_status,"process_exit_code":None if PROCESS is None or PROCESS.poll() is None else PROCESS.returncode,
            "uptime_seconds":round(time.time()-STARTED_AT,1),"report":report}

class Handler(BaseHTTPRequestHandler):
    def _send(self, code, payload):
        body=json.dumps(payload, sort_keys=True).encode()
        self.send_response(code); self.send_header("Content-Type","application/json")
        self.send_header("Content-Length",str(len(body))); self.end_headers(); self.wfile.write(body)
    def do_GET(self):
        if self.path in ("/healthz","/"):
            self._send(200,{"ok":True,"service":"Gaifia training web service","source":"Vella"})
        elif self.path == "/status":
            self._send(200,status_payload())
        elif self.path == "/report":
            report=STATE/"report.json"
            if report.exists(): self._send(200,json.loads(report.read_text(encoding="utf-8")))
            else: self._send(202,{"status":"training_not_finished"})
        else: self._send(404,{"error":"not_found"})
    def do_POST(self):
        if self.path == "/training/restart":
            launch_training(); self._send(202,{"accepted":True,"message":"bounded training started"})
        else: self._send(404,{"error":"not_found"})
    def log_message(self, *_): pass

def main():
    threading.Thread(target=launch_training,daemon=True).start()
    server=ThreadingHTTPServer(("0.0.0.0",int(os.getenv("PORT","10000"))),Handler)
    server.serve_forever()

if __name__ == "__main__": main()
