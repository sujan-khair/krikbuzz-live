#!/usr/bin/env python3
"""
Standalone contract test for a running Krikbuzz Live instance.
Usage: python3 tests/contract_test.py http://localhost:8080
"""
import json
import sys
import time
import urllib.error
import urllib.request

BASE = (sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8080").rstrip("/")


def req(method, path, body=None, token=None):
    data = json.dumps(body).encode() if body is not None else None
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    r = urllib.request.Request(f"{BASE}{path}", data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(r, timeout=8) as resp:
            return resp.status, json.loads(resp.read().decode())
    except urllib.error.HTTPError as e:
        raw = e.read().decode()
        try:
            return e.code, json.loads(raw)
        except Exception:
            return e.code, {"raw": raw}


def main():
    print(f"Testing Krikbuzz Live contract at {BASE} ...")

    st, data = req("GET", "/api/health")
    assert st == 200 and data.get("status") == "ok", f"Health failed: {st} {data}"
    print("  [PASS] GET /api/health -> {status: ok}")

    email = f"contract_{int(time.time())}@krikbuzz.live"
    st, data = req("POST", "/api/auth/signup", {"email": email, "password": "Password@1", "name": "Contract Fan"})
    assert st in (200, 201) and data.get("token"), f"Signup failed: {st} {data}"
    fan_token = data["token"]
    assert data["user"]["role"] == "fan"
    print("  [PASS] POST /api/auth/signup (role=fan)")

    st, data = req("POST", "/api/auth/login", {"email": "admin@krikbuzz.live", "password": "Admin@123"})
    assert st == 200 and data["user"]["role"] == "admin", f"Admin login failed: {st} {data}"
    admin_token = data["token"]
    print("  [PASS] POST /api/auth/login (role=admin)")

    st, _ = req("POST", "/api/matches/demo/simulate", {"action": "ball"}, token=fan_token)
    assert st == 403, f"Fan should get 403 on simulate, got {st}"
    print("  [PASS] RBAC: fan blocked from POST /api/matches/demo/simulate (403)")

    st, matches = req("GET", "/api/matches")
    assert st == 200 and isinstance(matches, list) and len(matches) >= 1
    print("  [PASS] GET /api/matches")

    st, balls = req("GET", "/api/matches/demo/balls?since=0")
    assert st == 200 and "balls" in balls
    print(f"  [PASS] GET /api/matches/demo/balls?since=0 ({len(balls['balls'])} balls)")

    st, mod = req("POST", "/api/matches/demo/chat", {"text": "you stupid idiot"}, token=fan_token)
    assert st == 422, f"Expected 422 moderation block, got {st} {mod}"
    print("  [PASS] AI moderation blocks abuse with HTTP 422")

    st, ask = req("POST", "/api/matches/demo/ask", {"question": "What is the weather tomorrow?"})
    assert st == 200 and ask.get("refused") is True
    print("  [PASS] Ask the match refuses out-of-scope question")

    st, lb = req("GET", "/api/matches/demo/leaderboard")
    assert st == 200 and "leaderboard" in lb
    print("  [PASS] GET /api/matches/demo/leaderboard")

    print("\nALL CONTRACT CHECKS PASSED!")


if __name__ == "__main__":
    main()
