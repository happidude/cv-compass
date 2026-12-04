#!/usr/bin/env python3
"""Measure search using owner-supplied judgments; emit aggregate numbers only."""

import argparse
import getpass
import http.cookiejar
import json
import math
import os
import statistics
import sys
import time
import urllib.error
import urllib.parse
import urllib.request


class MeasurementError(Exception):
    pass


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        # Never forward credentials, cookies or search data to another location.
        if fp is not None:
            fp.close()
        raise MeasurementError()


class Client:
    def __init__(self, url, timeout=30):
        parsed = urllib.parse.urlsplit(url)
        if (parsed.scheme not in ("http", "https") or not parsed.hostname
                or parsed.username or parsed.password or parsed.query or parsed.fragment):
            raise MeasurementError()
        if parsed.scheme == "http" and parsed.hostname not in ("localhost", "127.0.0.1", "::1"):
            raise MeasurementError()
        self.base = url.rstrip("/")
        self.timeout = timeout
        self.token = None
        # Ignore ambient proxy settings: data goes only to the owner-selected app.
        self.opener = urllib.request.build_opener(
            urllib.request.ProxyHandler({}), NoRedirect(),
            urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))

    def request(self, path, body=None, form=False):
        headers = {"Accept": "application/json"}
        data = None
        if body is not None:
            headers["Content-Type"] = (
                "application/x-www-form-urlencoded" if form else "application/json")
            data = (urllib.parse.urlencode(body) if form else json.dumps(body)).encode()
            if self.token:
                headers["X-XSRF-TOKEN"] = self.token
        request = urllib.request.Request(self.base + path, data=data, headers=headers)
        try:
            with self.opener.open(request, timeout=self.timeout) as response:
                raw = response.read()
                return json.loads(raw) if raw else None
        except urllib.error.HTTPError as error:
            error.close()
            raise MeasurementError() from None

    def login(self, user, password):
        self.token = self.request("/api/auth/csrf")["token"]
        self.request("/api/auth/login", {"username": user, "password": password}, form=True)
        self.token = self.request("/api/auth/csrf")["token"]
        if not isinstance(self.token, str) or not self.token:
            raise MeasurementError()


def scores(ranked, relevant, traps):
    top10, top30 = set(ranked[:10]), set(ranked[:30])
    positive = {key for key, grade in relevant.items() if grade >= 1}
    seen = set()
    dcg = 0.0
    for rank, key in enumerate(ranked[:10]):
        if key not in seen:
            dcg += (2 ** relevant.get(key, 0) - 1) / math.log2(rank + 2)
            seen.add(key)
    ideal = sum((2 ** grade - 1) / math.log2(rank + 2)
                for rank, grade in enumerate(sorted(relevant.values(), reverse=True)[:10]))
    return (len(top10 & positive) / 10, dcg / ideal if ideal else 0,
            len(top30 & positive) / len(positive) if positive else 0,
            len(top30 & set(traps)) if traps is not None else None)


def percentile(values, fraction):
    return sorted(values)[max(0, math.ceil(len(values) * fraction) - 1)]


def validate_questions(data):
    # Keep the question/judgment structure, with explicit requests so no catalog
    # names, province codes or unsupported D4a criteria are silently guessed.
    if not isinstance(data, list) or not data:
        raise MeasurementError()
    for question in data:
        if (not isinstance(question, dict) or not isinstance(question.get("relevant"), dict)
                or not isinstance(question.get("d4a"), dict)
                or not isinstance(question.get("v2"), dict)):
            raise MeasurementError()
        if any(not isinstance(key, str) or not key.isdecimal()
               or type(grade) is not int or grade not in (1, 2)
               for key, grade in question["relevant"].items()):
            raise MeasurementError()
        traps = question.get("crossTraps")
        if traps is not None and (not isinstance(traps, list) or any(
                not isinstance(key, str) or not key.isdecimal() for key in traps)):
            raise MeasurementError()
        if question["v2"].get("cursor"):
            raise MeasurementError()
        allowed = {"q", "company", "title", "companyId", "industry", "province",
                   "function", "seniority", "scope", "limit"}
        if set(question["d4a"]) - allowed:
            raise MeasurementError()
    return data


def measure(client, questions, runs=10):
    values = {engine: [] for engine in ("d4a", "v2")}
    elapsed = {engine: [] for engine in values}
    # Alternate order to reduce the advantage from warm caches.
    for run in range(runs):
        for question in questions:
            for engine in (("d4a", "v2") if run % 2 == 0 else ("v2", "d4a")):
                started = time.perf_counter()
                if engine == "d4a":
                    parameters = dict(question[engine], limit=30)
                    response = client.request("/api/candidates/search?" + urllib.parse.urlencode(
                        parameters, doseq=True))
                else:
                    response = client.request("/api/candidates/search/v2",
                                              dict(question[engine], limit=30))
                elapsed[engine].append((time.perf_counter() - started) * 1000)
                rows = response["content"]
                ranked = [str(row["id"]) for row in rows]
                if len(ranked) > 30 or len(set(ranked)) != len(ranked):
                    raise MeasurementError()
                values[engine].append(scores(ranked, question["relevant"],
                                             question.get("crossTraps")))
    result = {}
    for engine, measurements in values.items():
        result[engine] = {
            "questions": len(questions), "runs": runs,
            "p10": statistics.mean(row[0] for row in measurements),
            "ndcg10": statistics.mean(row[1] for row in measurements),
            "recall30": statistics.mean(row[2] for row in measurements),
            # Cross matches are a total over questions, averaged over runs.
            "cross": (sum(row[3] for row in measurements) / runs
                      if all(row[3] is not None for row in measurements) else None),
            "p50_ms": percentile(elapsed[engine], .5),
            "p95_ms": percentile(elapsed[engine], .95),
        }
    return result


def main(argv=None):
    parser = argparse.ArgumentParser(description=(
        "Measure D4a/v2 using session/CSRF; print aggregate JSON only. "
        "Private input: array of questions with relevant {ID: 1|2}, optional crossTraps, "
        "d4a (GET parameters), v2 (DSL body). See the runbook."))
    parser.add_argument("--url", required=True, help="HTTPS app URL; HTTP only for loopback")
    parser.add_argument("--user", required=True)
    parser.add_argument("--questions", required=True, help="Private owner-supplied JSON file")
    parser.add_argument("--password-env", help="Password environment variable name; default: getpass")
    parser.add_argument("--runs", type=int, default=10)
    parser.add_argument("--timeout", type=float, default=30)
    args = parser.parse_args(argv)
    try:
        if args.runs < 1 or not math.isfinite(args.timeout) or args.timeout <= 0:
            raise MeasurementError()
        with open(args.questions, encoding="utf-8") as source:
            questions = validate_questions(json.load(source))
        client = Client(args.url, args.timeout)
        password = (os.environ[args.password_env] if args.password_env
                    else getpass.getpass("Password: "))
        if not password:
            raise MeasurementError()
        client.login(args.user, password)
        password = None
        result = measure(client, questions, args.runs)
    except (Exception, KeyboardInterrupt):
        # Exception messages/URLs/HTTP bodies can contain private input.
        print("MEASUREMENT_FAILED", file=sys.stderr)
        return 1
    print(json.dumps(result, allow_nan=False, sort_keys=True))
    return 0


if __name__ == "__main__":
    sys.exit(main())
