#!/usr/bin/env python3
"""
Black-box QA probe of the running CodeMentor backend (docs/qa/TEST_CASES.md, API-* cases).

Talks only to http://127.0.0.1:8080 (and makes the backend contact local Ollama / closed local
ports). Restores default AI settings at the end. Standard library only.

    python3 scripts/qa/api_probe.py            # backend + Ollama must be running
"""
import concurrent.futures
import json
import sys
import time
import urllib.error
import urllib.request

BASE = "http://127.0.0.1:8080/api/v1"
WEB = {"X-CodeMentor-Client": "web", "Content-Type": "application/json"}
results = []


def call(method, path, body=None, headers=None, raw=None, timeout=60):
    h = dict(WEB if headers is None else headers)
    data = raw if raw is not None else (None if body is None else json.dumps(body).encode())
    req = urllib.request.Request(BASE + path if path.startswith("/") else path, data=data, method=method, headers=h)
    start = time.time()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            text = r.read().decode()
            return r.status, dict(r.headers), text, time.time() - start
    except urllib.error.HTTPError as e:
        return e.code, dict(e.headers), e.read().decode(), time.time() - start


def j(text):
    try:
        return json.loads(text)
    except ValueError:
        return {}


def check(case_id, title, ok, evidence):
    results.append((case_id, "PASS" if ok else "FAIL", title, evidence))
    print(f"{case_id:8} {'PASS' if ok else 'FAIL'}  {title}\n          {evidence}")


def version(path):
    s, h, t, _ = call("GET", path)
    return h.get("ETag") or h.get("Etag")


def problem_ok(text):
    p = j(text)
    return "code" in p and "correlationId" in p and "trace" not in text.lower() and "Exception" not in text


# ---------------------------------------------------------------- baseline
s, _, t, dt = call("GET", "/ai/status")
check("API-01", "AI status READY with real Ollama", s == 200 and j(t).get("state") == "READY", f"{s} {t[:160]} ({dt*1000:.0f} ms)")

# ---------------------------------------------------------------- local-exposure protections
s, _, t, _ = call("POST", "/ai/settings/reset", {"confirm": True}, headers={"Content-Type": "application/json"})
check("SEC-01", "Mutation without X-CodeMentor-Client is rejected", s == 403, f"{s} {t[:120]}")
s, _, t, _ = call("GET", "/ai/status", headers={"Host": "evil.example.com"})
check("SEC-02", "Foreign Host header rejected (DNS rebinding)", 400 <= s < 500, f"{s} {t[:120]}")
s, h, t, _ = call("OPTIONS", "/ai/connection", headers={"Origin": "http://evil.example.com", "Access-Control-Request-Method": "PUT"})
check("SEC-03", "CORS preflight from foreign origin not allowed", "Access-Control-Allow-Origin" not in h, f"{s} ACAO={h.get('Access-Control-Allow-Origin')}")

# ---------------------------------------------------------------- input validation
bad_urls = ["http://user:pw@localhost:11434", "http://localhost:11434/api", "ftp://localhost:11434",
            "javascript:alert(1)", "http://localhost:99999", "", "http://" + "a" * 300 + ":1", "http://local host:1"]
codes = []
for u in bad_urls:
    s, _, t, _ = call("PUT", "/ai/connection", {"baseUrl": u})
    codes.append((u[:30], s, j(t).get("code")))
check("VAL-01", "Invalid Ollama URLs rejected with 4xx", all(400 <= c[1] < 500 for c in codes), str(codes))
s, _, t, _ = call("PUT", "/ai/connection", {"baseUrl": "http://localhost:11434", "evil": 1})
check("VAL-02", "Unknown JSON field rejected", s == 400 and problem_ok(t), f"{s} {t[:140]}")
s, _, t, _ = call("PUT", "/ai/connection", raw=b"{not json")
check("VAL-03", "Malformed JSON is a Problem Detail (no stack trace)", s == 400 and problem_ok(t), f"{s} {t[:140]}")
s, _, t, _ = call("PUT", "/ai/routing/NOT_A_TASK", {"model": "qwen3:4b"})
check("VAL-04", "Unknown task type rejected", s == 400 and problem_ok(t), f"{s} {j(t).get('code')}")
s, _, t, _ = call("PUT", "/ai/routing/EXPLANATION", {"taskType": "QUICK_TASK", "model": "qwen3:4b"})
check("VAL-05", "Body taskType must match the path", s == 400, f"{s} {j(t).get('code')}")
s, _, t, _ = call("PUT", "/ai/routing/EXPLANATION", {"model": "mistral:7b"})
check("VAL-06", "Uninstalled model rejected (422 MODEL_NOT_INSTALLED)", s == 422 and j(t).get("code") == "MODEL_NOT_INSTALLED", f"{s} {t[:160]}")
s, _, t, _ = call("PUT", "/ai/routing/EMBEDDING", {"model": "qwen3:4b"})
check("VAL-07", "Chat model as embedding rejected (MODEL_INCOMPATIBLE)", s == 422 and j(t).get("code") == "MODEL_INCOMPATIBLE", f"{s} {j(t).get('code')}")
s, _, t, _ = call("PUT", "/ai/routing/EMBEDDING", {"model": "bge-m3:latest", "fallbackModel": "bge-m3:latest"})
check("VAL-08", "Embedding fallback rejected", s == 400, f"{s} {j(t).get('code')}")
rt = j(call("GET", "/ai/runtime")[2])
base = {k: rt[k] for k in rt if k != "version"}
bad_rt = [("keepAlive", "forever"), ("keepAlive", "1d"), ("maxConcurrentGenerations", 0), ("maxConcurrentGenerations", 5),
          ("memoryMode", "TURBO"), ("memoryCeilingBytes", 1), ("thinkingAllowanceTokens", -1)]
res = []
for k, v in bad_rt:
    s, _, t, _ = call("PUT", "/ai/runtime", {**base, k: v})
    res.append((k, v, s))
check("VAL-09", "Invalid runtime values rejected with 400", all(r[2] == 400 for r in res), str(res))
s, _, t, _ = call("PUT", "/ai/runtime", base, headers={**WEB, "If-Match": '"0"'})
check("VAL-10", "Stale If-Match → 412 SETTINGS_VERSION_CONFLICT", s == 412 and j(t).get("code") == "SETTINGS_VERSION_CONFLICT", f"{s}")
s, _, t, _ = call("PUT", "/ai/runtime", base, headers={**WEB, "If-Match": "garbage"})
check("VAL-11", "Malformed If-Match → 400", s == 400, f"{s} {j(t).get('code')}")
s, _, t, _ = call("POST", "/generations/not-a-uuid/cancel")
s2, _, t2, _ = call("POST", "/generations/01a22667-4702-7fb7-bb62-a9d0242af43f/cancel")
check("VAL-12", "Cancel: bad id → 400, unknown id → 404 GENERATION_NOT_FOUND", s == 400 and s2 == 404 and j(t2).get("code") == "GENERATION_NOT_FOUND", f"{s} / {s2} {j(t2).get('code')}")
s, _, t, _ = call("POST", "/ai/models/qwen3:4b/unload")
s2, _, t2, _ = call("POST", "/ai/models/..%2F..%2Fetc%2Fpasswd/unload")
check("VAL-13", "Unload of a not-loaded / traversal-like model name is a clean 4xx", s == 404 and 400 <= s2 < 500, f"{s} {j(t).get('code')} / {s2} {j(t2).get('code')}")
s, _, t, _ = call("POST", "/ai/settings/reset", {"confirm": False})
check("VAL-14", "Reset without confirmation → 409 CONFIRMATION_REQUIRED", s == 409, f"{s} {j(t).get('code')}")
s, _, t, _ = call("POST", "/ai/health-check", {"tasks": ["BOGUS"]})
check("VAL-15", "Health check with unknown task → 400", s == 400, f"{s} {j(t).get('code')}")
s, _, t, _ = call("PUT", "/ai/connection", raw=b'{"baseUrl":"' + b"a" * 3_000_000 + b'"}')
check("VAL-16", "3 MB request body handled without 5xx", 400 <= s < 500, f"{s} {j(t).get('code')}")
s, _, t, _ = call("POST", "/ai/connection", {"baseUrl": "x"})
check("VAL-17", "Wrong method → 405 Problem Detail", s == 405 and problem_ok(t), f"{s} {j(t).get('code')}")

# ---------------------------------------------------------------- connection test behaviour
s, _, t, dt = call("POST", "/ai/connection/test", {"baseUrl": "http://127.0.0.1:1"})
check("OLL-01", "Test against closed port → reachable=false quickly", s == 200 and j(t).get("reachable") is False and dt < 3, f"{t[:160]} ({dt:.2f}s)")
s, _, t, dt = call("POST", "/ai/connection/test", {"baseUrl": "http://127.0.0.1:8080"})
err = (j(t).get("error") or {}).get("code")
check("OLL-02", "Test against a non-Ollama HTTP server reports 'not Ollama' (not a model error)", j(t).get("reachable") is False and err not in ("MODEL_NOT_INSTALLED",), f"{t[:220]}")
s, _, t, dt = call("POST", "/ai/connection/test", {"baseUrl": "http://10.255.255.1:11434"})
check("OLL-03", "Test against unroutable host is bounded by the connect timeout", j(t).get("reachable") is False and dt < 6, f"{(j(t).get('error') or {}).get('code')} ({dt:.2f}s)")

# ---------------------------------------------------------------- model switching (real Ollama)
etag = version("/ai/routing")
s, _, t, _ = call("PUT", "/ai/routing/QUICK_TASK", {"model": "gemma3:4b", "fallbackModel": "llama3.2:3b"}, headers={**WEB, "If-Match": etag})
r = j(t).get("route", {})
check("OLL-04", "Switch QUICK_TASK to gemma3:4b with If-Match", s == 200 and r.get("model") == "gemma3:4b" and r.get("status") == "OK", f"{s} {json.dumps(r)[:160]}")
s, _, t, _ = call("PUT", "/ai/routing/QUICK_TASK", {"model": "gemma3:4b"}, headers={**WEB, "If-Match": etag})
check("OLL-05", "Re-using the old version after the switch → 412", s == 412, f"{s}")

# ---------------------------------------------------------------- concurrency of health checks
def hc():
    return call("POST", "/ai/health-check", {"tasks": ["QUICK_TASK", "EMBEDDING"]}, timeout=300)
with concurrent.futures.ThreadPoolExecutor(2) as ex:
    outs = list(ex.map(lambda _: hc(), range(2)))
check("OLL-06", "Two concurrent health checks both complete (serialized by the gate)", all(o[0] == 200 and j(o[2]).get("overall") in ("PASS", "WARN") for o in outs),
      f"{[(o[0], j(o[2]).get('overall'), round(o[3], 1)) for o in outs]}")
s, _, t, _ = call("GET", "/ai/models/loaded")
check("OLL-07", "Health checks leave no probed model loaded", s == 200 and j(t) == [], f"{t[:120]}")

# ---------------------------------------------------------------- Ollama unavailable (via settings, Ollama itself untouched)
etag = version("/ai/connection")
s, _, t, _ = call("PUT", "/ai/connection", {"baseUrl": "http://127.0.0.1:1"}, headers={**WEB, "If-Match": etag})
st = j(call("GET", "/ai/status")[2])
check("OLL-08", "Unreachable Ollama → status UNAVAILABLE", st.get("state") == "UNAVAILABLE" and st.get("ollamaReachable") is False, json.dumps(st)[:200])
s, _, t, _ = call("GET", "/ai/models")
check("OLL-09", "Model list while unavailable → 503 AI_UNAVAILABLE with hint", s == 503 and j(t).get("code") == "AI_UNAVAILABLE" and j(t).get("hint"), f"{s} {t[:200]}")
s, _, t, _ = call("GET", "/ai/routing")
statuses = {r["taskType"]: r["status"] for r in j(t).get("routes", [])}
check("OLL-10", "Routing still readable while unavailable (last known models)", s == 200 and set(statuses.values()) <= {"OK", "FALLBACK", "MISSING", "INCOMPATIBLE"}, f"{s} {statuses}")
s, _, t, dt = call("POST", "/ai/health-check", {})
check("OLL-11", "Health check while unavailable → FAIL with start hint, fast", s == 200 and j(t).get("overall") == "FAIL" and dt < 5, f"{j(t).get('overall')} hint={j(t).get('tasks', [{}])[0].get('hint')} ({dt:.2f}s)")
info = j(call("GET", "/system/info")[2])
check("OLL-12", "Privacy facts follow the configured address", info["networkDestinations"][0]["host"] == "127.0.0.1:1", json.dumps(info["networkDestinations"]))

# ---------------------------------------------------------------- restore defaults
s, _, t, _ = call("POST", "/ai/settings/reset", {"confirm": True})
st = j(call("GET", "/ai/status")[2])
check("OLL-13", "Reset restores defaults and READY state", s == 200 and st.get("state") == "READY" and j(t)["routing"]["routes"][7]["model"] == "llama3.2:3b", f"{s} state={st.get('state')}")

# ---------------------------------------------------------------- performance (real measurements, not benchmarks)
times = []
for _ in range(5):
    times.append(call("GET", "/ai/status")[3] * 1000)
check("PERF-01", "Cached AI status responds quickly (5 calls)", max(times[1:]) < 200, f"ms={[round(x) for x in times]}")
s, _, t, dt = call("POST", "/ai/models/refresh")
check("PERF-02", "Model refresh (tags + show + dims) time", s == 200, f"{len(j(t))} models in {dt:.2f}s")

fails = [r for r in results if r[1] == "FAIL"]
print(f"\n{len(results) - len(fails)} passed, {len(fails)} failed")
json.dump(results, open(sys.argv[1] if len(sys.argv) > 1 else "/dev/null", "w"), indent=1)
