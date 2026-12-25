"""Answers like Home Assistant for the virtual TV, and writes down what it was asked to do."""
import json
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer

STATES = [{"entity_id": i, "state": "on", "attributes": {"friendly_name": n}} for i, n in [
    ("scene.movie", "Movie"), ("scene.normal", "Lights normal"), ("scene.paused", "Paused"),
    ("light.leds", "LEDs"), ("sensor.power", "Not for lights")]]


class Handler(BaseHTTPRequestHandler):
    def answer(self):
        body = self.rfile.read(int(self.headers.get("Content-Length", 0))).decode()
        ok = self.headers.get("Authorization") == "Bearer good-token"
        print(self.command, self.path, body, "ok" if ok else "wrong token", flush=True)
        out = json.dumps(STATES if self.path == "/api/states" else {}).encode()
        self.send_response(200 if ok else 401)
        self.send_header("Content-Length", str(len(out)))
        self.end_headers()
        self.wfile.write(out)

    do_GET = do_POST = answer

    def log_message(self, *args):
        pass


HTTPServer(("0.0.0.0", int(sys.argv[1])), Handler).serve_forever()
