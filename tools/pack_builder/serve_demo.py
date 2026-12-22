"""Demo-only OTA + telemetry endpoint for the jury demo (step 5: back online → signed pack update).

  python serve_demo.py dist 8080      → set the app's Update server to http://<laptop-ip>:8080

Serves latest.json and *.pack from the folder; accepts POST /telemetry and logs the anonymised counters.
In production this role belongs to the platform services (MinIO + API gateway), not this script.
"""
import http.server
import json
import sys
from functools import partial

root = sys.argv[1] if len(sys.argv) > 1 else "dist"
port = int(sys.argv[2]) if len(sys.argv) > 2 else 8080


class Handler(http.server.SimpleHTTPRequestHandler):
    def do_POST(self):
        if self.path != "/telemetry":
            self.send_error(404); return
        body = self.rfile.read(int(self.headers.get("Content-Length", 0)))
        print("telemetry:", json.loads(body or b"{}"))
        self.send_response(204); self.end_headers()


print(f"serving {root} on :{port}")
http.server.ThreadingHTTPServer(("0.0.0.0", port), partial(Handler, directory=root)).serve_forever()
