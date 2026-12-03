import contextlib
import copy
import importlib.util
import io
import json
import os
from pathlib import Path
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from unittest.mock import patch
from urllib.parse import parse_qs, urlsplit


spec = importlib.util.spec_from_file_location(
    "search_measure", Path(__file__).resolve().parents[1] / "search-v2-measure.py")
measure = importlib.util.module_from_spec(spec)
spec.loader.exec_module(measure)

PRIVATE = "private-marker-do-not-output"
QUESTION = {"id": PRIVATE, "text": PRIVATE, "relevant": {"11": 2, "12": 1},
            "crossTraps": ["13"], "d4a": {"title": PRIVATE},
            "v2": {"position": {"freeText": [PRIVATE]}}}


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def reply(self, body, cookie=None, status=200):
        self.send_response(status)
        if cookie:
            self.send_header("Set-Cookie", cookie)
        self.end_headers()
        if body is not None:
            self.wfile.write(json.dumps(body).encode())

    def do_GET(self):
        if self.path == "/redirect":
            self.send_response(302)
            self.send_header("Location", "https://example.invalid/" + PRIVATE)
            self.end_headers()
        elif self.path == "/api/auth/csrf":
            logged_in = "SESSION=authenticated" in self.headers.get("Cookie", "")
            self.reply({"token": "fresh" if logged_in else "initial"}, "XSRF-TOKEN=csrf; Path=/")
        elif self.path.startswith("/api/candidates/search?"):
            self.server.events.append(("d4a", parse_qs(urlsplit(self.path).query)))
            if "SESSION=authenticated" not in self.headers.get("Cookie", ""):
                self.reply({"error": PRIVATE}, status=401)
                return
            self.reply({"content": [{"id": 13, "fullName": PRIVATE}, {"id": 12}, {"id": 11}]})
        else:
            self.reply({"error": PRIVATE}, status=404)

    def do_POST(self):
        body = self.rfile.read(int(self.headers["Content-Length"]))
        if self.path == "/api/auth/login":
            self.server.events.append(("login", parse_qs(body.decode())))
            if (self.headers.get("X-XSRF-TOKEN") != "initial"
                    or "XSRF-TOKEN=csrf" not in self.headers.get("Cookie", "")):
                self.reply({"error": PRIVATE}, status=403)
                return
            self.reply(None, "SESSION=authenticated; Path=/", 204)
        elif self.path == "/api/candidates/search/v2":
            self.server.events.append(("v2", json.loads(body)))
            if (self.headers.get("X-XSRF-TOKEN") != "fresh"
                    or "SESSION=authenticated" not in self.headers.get("Cookie", "")):
                self.reply({"error": PRIVATE}, status=403)
                return
            self.reply({"content": [{"id": 11, "fullName": PRIVATE}, {"id": 12}]})


class MeasureTests(unittest.TestCase):
    def setUp(self):
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.server.events = []
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.url = "http://127.0.0.1:" + str(self.server.server_port)

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join()

    def test_real_session_csrf_refresh_metrics_and_limits(self):
        client = measure.Client(self.url)
        client.login("owner", PRIVATE)
        result = measure.measure(client, [QUESTION], 2)
        self.assertEqual(result["v2"]["ndcg10"], 1)
        self.assertLess(result["d4a"]["ndcg10"], 1)
        self.assertEqual(result["v2"]["p10"], .2)
        self.assertEqual(result["v2"]["recall30"], 1)
        self.assertEqual(result["d4a"]["cross"], 1)
        self.assertEqual(result["v2"]["cross"], 0)
        self.assertGreaterEqual(result["v2"]["p95_ms"], result["v2"]["p50_ms"])
        searches = self.server.events[1:]
        self.assertEqual([event[0] for event in searches], ["d4a", "v2", "v2", "d4a"])
        self.assertEqual(searches[0][1]["limit"], ["30"])
        self.assertEqual(searches[1][1]["limit"], 30)

    def test_output_contains_only_aggregates_and_error_is_redacted(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "questions.json"
            path.write_text(json.dumps([QUESTION]), encoding="utf-8")
            arguments = ["--url", self.url, "--user", PRIVATE, "--questions", str(path),
                         "--password-env", "SEARCH_TEST_PASSWORD", "--runs", "1"]
            stdout, stderr = io.StringIO(), io.StringIO()
            with patch.dict(os.environ, SEARCH_TEST_PASSWORD=PRIVATE), \
                    contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(stderr):
                self.assertEqual(measure.main(arguments), 0)
            self.assertNotIn(PRIVATE, stdout.getvalue() + stderr.getvalue())
            self.assertEqual(set(json.loads(stdout.getvalue())), {"d4a", "v2"})
            path.write_text(PRIVATE, encoding="utf-8")
            with contextlib.redirect_stderr(stderr):
                self.assertEqual(measure.main(arguments), 1)
            self.assertEqual(stderr.getvalue(), "MEASUREMENT_FAILED\n")

    def test_missing_cross_labels_are_unknown_and_empty_judgments_are_zero(self):
        question = copy.deepcopy(QUESTION)
        question.pop("crossTraps")
        client = measure.Client(self.url)
        client.login("owner", PRIVATE)
        result = measure.measure(client, [question], 1)
        self.assertIsNone(result["v2"]["cross"])
        self.assertEqual(measure.scores(["1", "1"], {}, None), (0, 0, 0, None))
        self.assertEqual(measure.scores(["1", "1"], {"1": 2}, []), (.1, 1, 1, 0))

    def test_validation_and_transport_constraints(self):
        self.assertEqual(measure.validate_questions([QUESTION]), [QUESTION])
        for change in ({"relevant": {"11": 3}}, {"crossTraps": "11"},
                       {"v2": {"cursor": "opaque"}}, {"d4a": {"offset": 30}}):
            with self.assertRaises(measure.MeasurementError):
                measure.validate_questions([dict(QUESTION, **change)])
        for url in ("http://remote.example", "https://user:pass@example.com",
                    "https://example.com?private", "file:///tmp/input"):
            with self.assertRaises(measure.MeasurementError):
                measure.Client(url)
        with self.assertRaises(measure.MeasurementError):
            measure.NoRedirect().redirect_request(None, None, 302, "", {}, "https://example.com")

    def test_http_failure_does_not_print_body_or_url(self):
        client = measure.Client(self.url)
        with self.assertRaises(measure.MeasurementError):
            client.request("/" + PRIVATE)

    def test_real_redirect_response_is_closed_and_not_followed(self):
        with self.assertRaises(measure.MeasurementError):
            measure.Client(self.url).request("/redirect")


if __name__ == "__main__":
    unittest.main()
