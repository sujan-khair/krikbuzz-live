#!/usr/bin/env python3
"""
50-client concurrent WebSocket fan-out latency & reconnect replay verifier.
Requires: pip install websockets
Usage: python3 tests/load_test_50_clients.py ws://localhost:8080/ws?matchId=demo
"""
import asyncio
import json
import sys
import time

try:
    import websockets
except ImportError:
    print("Install websockets first: pip install websockets")
    sys.exit(1)

WS_BASE = sys.argv[1] if len(sys.argv) > 1 else "ws://localhost:8080/ws?matchId=demo"
CLIENT_COUNT = 50


async def fan_client(cid, arrivals, first_seq_box):
    url = f"{WS_BASE}&since=0"
    async with websockets.connect(url) as ws:
        while True:
            raw = await asyncio.wait_for(ws.recv(), timeout=15)
            msg = json.loads(raw)
            if msg.get("type") == "ball" and not msg.get("replay"):
                seq = msg["seq"]
                if first_seq_box["seq"] is None:
                    first_seq_box["seq"] = seq
                if seq == first_seq_box["seq"]:
                    arrivals[cid] = time.perf_counter()
                    return seq


async def main():
    arrivals = {}
    first_seq_box = {"seq": None}
    print(f"Connecting {CLIENT_COUNT} concurrent fans to {WS_BASE} ...")
    tasks = [asyncio.create_task(fan_client(i, arrivals, first_seq_box)) for i in range(CLIENT_COUNT)]
    results = await asyncio.gather(*tasks)

    times = list(arrivals.values())
    spread_ms = (max(times) - min(times)) * 1000
    print(f"All {CLIENT_COUNT} clients received live ball seq #{first_seq_box['seq']}")
    print(f"Fan-out spread across 50 clients: {spread_ms:.1f} ms (budget: < 1000 ms)")
    assert spread_ms < 1000, f"Fan-out exceeded 1s budget: {spread_ms:.1f} ms"
    assert len(set(results)) == 1, "Clients received mismatched seq!"

    # Test reconnect replay from (seq - 2)
    replay_from = max(0, first_seq_box["seq"] - 2)
    replayed = []
    async with websockets.connect(f"{WS_BASE}&since={replay_from}") as ws:
        for _ in range(5):
            try:
                raw = await asyncio.wait_for(ws.recv(), timeout=1.5)
                msg = json.loads(raw)
                if msg.get("type") == "ball":
                    replayed.append(msg["seq"])
            except asyncio.TimeoutError:
                break
    assert replayed == sorted(replayed), f"Replay out of order: {replayed}"
    assert all(s > replay_from for s in replayed), f"Replay included old seq: {replayed}"
    print(f"[PASS] Reconnect replay from since={replay_from} returned strictly ordered {replayed}")


if __name__ == "__main__":
    asyncio.run(main())
