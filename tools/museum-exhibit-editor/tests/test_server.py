import http.client
import json
import os
import re
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from pathlib import Path

from helpers import FIX_REL, TOOL, TempResources, fixture, sha

from exhibit_editor import browser
from exhibit_editor.server import BYE_GRACE_S, SILENCE_S, EditorServer, Lifecycle

PORT = 15595  # in-process server (the entry-point test uses port 0, as run.ps1 does)


class ServerCase(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.res = TempResources({k: fixture(k) for k in ("sword_hanger", "catch_board")})
        cls.web = Path(tempfile.mkdtemp(prefix="exhibit_editor_web_"))
        (cls.web / "index.html").write_text('<meta name="exhibit-token" content="{{TOKEN}}"><title>t</title>',
                                            encoding="utf-8")
        (cls.web / "vendor").mkdir()
        (cls.web / "vendor" / "a.js").write_text("export const a = 1;", encoding="utf-8")
        (cls.web / "secret.txt").write_text("no", encoding="utf-8")
        cls.cfg = cls.res.tmp / "cfg.json"
        cls.srv = EditorServer(PORT, cls.web, cls.res.resources, None, config_file=cls.cfg)
        cls.thread = threading.Thread(target=cls.srv.serve_forever, kwargs={"poll_interval": 0.1}, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls):
        cls.srv.shutdown()
        cls.srv.server_close()
        cls.thread.join(5)
        cls.res.close()
        import shutil
        shutil.rmtree(cls.web, ignore_errors=True)

    def req(self, method, path, body=None, headers=None, host=None):
        c = http.client.HTTPConnection("127.0.0.1", PORT, timeout=10)
        h = {"Host": host or f"127.0.0.1:{PORT}"}
        h.update(headers or {})
        data = json.dumps(body).encode() if isinstance(body, (dict, list)) else body
        c.request(method, path, body=data, headers=h)
        r = c.getresponse()
        out = r.read()
        c.close()
        return r.status, dict(r.getheaders()), out

    def tok(self):
        return {"X-Exhibit-Token": self.srv.token, "Content-Type": "application/json"}


class TestHttp(ServerCase):
    def test_bound_to_loopback_only(self):
        self.assertEqual(self.srv.server_address[0], "127.0.0.1")

    def test_index_gets_token(self):
        s, h, b = self.req("GET", "/")
        self.assertEqual(s, 200)
        self.assertIn(self.srv.token.encode(), b)
        self.assertNotIn(b"{{TOKEN}}", b)
        self.assertEqual(h["Cache-Control"], "no-store")

    def test_static_types_and_refusals(self):
        s, h, _ = self.req("GET", "/vendor/a.js")
        self.assertEqual((s, h["Content-Type"]), (200, "text/javascript; charset=utf-8"))
        for p in ("/secret.txt", "/../helpers.py", "/vendor/%2e%2e/%2e%2e/x.js", "/missing.js", "/C:/x.js",
                  "/vendor\\a.js"):
            with self.subTest(p=p):
                s, _, b = self.req("GET", p)
                self.assertEqual(s, 404)
                self.assertEqual(json.loads(b)["error"], "not found")

    def test_host_and_origin(self):
        self.assertEqual(self.req("GET", "/api/session", host="evil.example:15595")[0], 403)
        self.assertEqual(self.req("GET", "/api/session", host=f"localhost:{PORT}")[0], 200)
        self.assertEqual(self.req("GET", "/api/session", headers={"Origin": "http://evil.example"})[0], 403)
        self.assertEqual(self.req("GET", "/api/session", headers={"Origin": f"http://127.0.0.1:{PORT}"})[0], 200)

    def test_post_needs_token(self):
        self.assertEqual(self.req("POST", "/api/heartbeat", b"{}")[0], 403)
        self.assertEqual(self.req("POST", "/api/heartbeat", b"{}", {"X-Exhibit-Token": "wrong"})[0], 403)
        self.assertEqual(self.req("POST", "/api/heartbeat", b"{}", self.tok())[0], 200)
        self.assertEqual(self.req("POST", "/api/save", {"base": {}, "changes": []})[0], 403)

    def test_session(self):
        s, _, b = self.req("GET", "/api/session")
        d = json.loads(b)
        self.assertEqual(d["app"], "Aetherhaven Museum Exhibit Editor")
        self.assertIsNone(d["assetsZip"])
        self.assertFalse(d["posesRead"])
        self.assertEqual(d["writable"][1], "Server/Aetherhaven/Museum/Poses/core.json")

    def test_asset_refusals(self):
        for p in ("/asset/Server/Item/x.json", "/asset/Common/../x.png", "/asset/Common/none.png",
                  "/asset/Common/x.exe"):
            with self.subTest(p=p):
                s, _, b = self.req("GET", p)
                self.assertEqual(s, 404)

    def test_save_round_trip_and_conflict(self):
        s, _, b = self.req("GET", "/api/catalog")
        cat = json.loads(b)
        rel = f"{FIX_REL}/sword_hanger.json"
        base = {rel: cat["kinds"]["sword_hanger"]["sha256"]}
        change = {"level": 1, "kind": "sword_hanger", "field": "pose", "value": {"yaw": 105}}
        s, _, b = self.req("POST", "/api/save", {"base": base, "changes": [change], "dryRun": True}, self.tok())
        self.assertEqual(s, 200)
        self.assertIn('+    "yaw": 105,', json.loads(b)["files"][0]["diff"])
        self.assertEqual(sha(self.res.kind("sword_hanger").read_bytes()), base[rel])
        s, _, b = self.req("POST", "/api/save", {"base": base, "changes": [change]}, self.tok())
        out = json.loads(b)
        self.assertEqual(s, 200, out)
        self.assertEqual(out["files"][0]["sha256"], sha(self.res.kind("sword_hanger").read_bytes()))
        # the catalog reads the new numbers back at once
        cat2 = json.loads(self.req("GET", "/api/catalog")[2])
        self.assertEqual(cat2["kinds"]["sword_hanger"]["data"]["pose"]["yaw"], 105)
        # the old hash is now stale
        s, _, b = self.req("POST", "/api/save", {"base": base, "changes": [change]}, self.tok())
        self.assertEqual(s, 409)
        # restore
        self.res.kind("sword_hanger").write_bytes(fixture("sword_hanger"))

    def test_save_bad_body(self):
        s, _, b = self.req("POST", "/api/save", b"not json", self.tok())
        self.assertEqual(s, 400)
        s, _, b = self.req("POST", "/api/save", {"base": {}, "changes": [{"level": 1, "kind": "sword_hanger",
                                                                          "field": "cells", "value": 1}]}, self.tok())
        self.assertEqual(s, 400)
        self.assertEqual(json.loads(b)["errors"][0]["index"], 0)

    def test_config_round_trip(self):
        s, _, b = self.req("POST", "/api/config", {"snapMove": 0.0625, "view": "front", "looked": ["a"], "x": 1},
                           self.tok())
        self.assertEqual(s, 200)
        d = json.loads(self.req("GET", "/api/config")[2])
        self.assertEqual((d["snapMove"], d["view"], d["looked"], d["x"]), (0.0625, "front", ["a"], 1))

    def test_resolve_unknown_404(self):
        self.assertEqual(self.req("GET", "/api/resolve?item=Nope")[0], 404)
        self.assertEqual(self.req("GET", "/api/resolve?item=../x")[0], 404)
        self.assertEqual(self.req("GET", "/api/resolve")[0], 400)

    def test_bye_without_token_is_204_and_ignored_with_no_window(self):
        s, _, _ = self.req("POST", "/api/bye", b"")
        self.assertEqual(s, 204)
        self.assertIsNone(self.srv.lifecycle.should_stop(time.monotonic() + 60))


class TestLifecycle(unittest.TestCase):
    def test_none_mode_never_stops(self):
        life = Lifecycle("none")
        life.bye()
        self.assertIsNone(life.should_stop(time.monotonic() + 10 * SILENCE_S))

    def test_process_mode(self):
        life = Lifecycle("process")
        self.assertIsNone(life.should_stop())
        life.bye()
        now = time.monotonic()
        self.assertIsNone(life.should_stop(now + 1))
        life.heartbeat()  # a reload: the new page beats within the grace
        self.assertIsNone(life.should_stop(now + BYE_GRACE_S + 1))
        life.bye()
        self.assertIn("bye", life.should_stop(time.monotonic() + BYE_GRACE_S + 0.1))
        life2 = Lifecycle("process")
        life2.process_gone = True
        self.assertEqual(life2.should_stop(), "browser window closed")
        life2.heartbeat()
        self.assertIsNone(Lifecycle("process").should_stop(time.monotonic() + 10 * SILENCE_S))

    def test_beacon_mode_silence(self):
        life = Lifecycle("beacon")
        self.assertIsNone(life.should_stop(time.monotonic() + 10 * SILENCE_S))  # never beat: waits
        life.heartbeat()
        self.assertIsNone(life.should_stop(time.monotonic() + SILENCE_S - 5))
        self.assertIn("silent", life.should_stop(time.monotonic() + SILENCE_S + 1))


class TestBrowserCommand(unittest.TestCase):
    def test_edge_app_mode_first(self):
        calls = []

        def popen(args, **kw):
            calls.append(args)
            return "proc"

        proc, how = browser.open_window("http://127.0.0.1:1/", popen=popen,
                                        find=lambda exe, fixed: "C:/edge/msedge.exe" if exe == "msedge.exe" else None,
                                        fallback=lambda url: self.fail("fallback used"))
        self.assertEqual((proc, how), ("proc", "edge"))
        a = calls[0]
        self.assertEqual(a[0], "C:/edge/msedge.exe")
        self.assertIn("--app=http://127.0.0.1:1/", a)
        self.assertIn("--no-first-run", a)
        self.assertIn("--window-size=1500,950", a)
        prof = [x for x in a if x.startswith("--user-data-dir=")][0]
        self.assertIn(os.path.join("Aetherhaven", "museum-exhibit-editor", "edge-profile"), prof)
        self.assertNotIn(str(TOOL.parents[1]).lower(), prof.lower())  # never inside the repo

    def test_chrome_then_default(self):
        proc, how = browser.open_window("u", popen=lambda a, **k: "p",
                                        find=lambda exe, fixed: "chrome" if exe == "chrome.exe" else None)
        self.assertEqual(how, "chrome")
        opened = []
        proc, how = browser.open_window("u", popen=lambda a, **k: "p", find=lambda exe, fixed: None,
                                        fallback=opened.append)
        self.assertEqual((proc, how, opened), (None, "default", ["u"]))


class TestEntryPoint(unittest.TestCase):
    """python -m exhibit_editor.main --no-browser: the first stdout line, the session answer, then stopped by pid."""

    def test_main_no_browser(self):
        res = TempResources({"sword_hanger": fixture("sword_hanger")})
        env = dict(os.environ, PYTHONPATH=str(TOOL / "src"), PYTHONDONTWRITEBYTECODE="1")
        # no --port: the default (0, the OS picks a free port) that run.ps1 uses with no arguments
        p = subprocess.Popen([sys.executable, "-m", "exhibit_editor.main", "--no-browser",
                              "--resources", str(res.resources), "--config", str(res.tmp / "c.json")],
                             stdout=subprocess.PIPE, stderr=subprocess.PIPE, env=env, cwd=str(res.tmp))
        try:
            line = p.stdout.readline().decode().strip()
            m = re.fullmatch(r"Museum Exhibit Editor on http://127\.0\.0\.1:(\d+)/", line)
            self.assertIsNotNone(m, line)
            port = int(m.group(1))
            self.assertGreater(port, 0)
            c = http.client.HTTPConnection("127.0.0.1", port, timeout=10)
            c.request("GET", "/api/session", headers={"Host": f"127.0.0.1:{port}"})
            r = c.getresponse()
            self.assertEqual(r.status, 200)
            self.assertEqual(json.loads(r.read())["resources"], str(res.resources.resolve()))
            c.close()
        finally:
            p.terminate()  # the tracked child only
            try:
                p.wait(10)
            except subprocess.TimeoutExpired:
                p.kill()
                p.wait(10)
            p.stdout.close()
            p.stderr.close()
            res.close()
        self.assertIsNotNone(p.returncode)


if __name__ == "__main__":
    unittest.main()
