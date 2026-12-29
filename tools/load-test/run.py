"""동시 사용자 1·10·30명으로 locustfile.py를 차례로 실행하고 결과를 한 줄씩 출력한다.

사용법: python run.py 이름 repeat|unique [--host http://127.0.0.1:18080] [--seconds 30]
"""
import argparse
import csv
import json
import os
import subprocess
import sys
import tempfile
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
parser = argparse.ArgumentParser()
parser.add_argument("name")
parser.add_argument("mode", choices=["repeat", "unique"])
parser.add_argument("--host", default="http://127.0.0.1:18080")
parser.add_argument("--mock", default="http://127.0.0.1:18434")
parser.add_argument("--seconds", type=int, default=30)
parser.add_argument("--users", default="1,10,30")
args = parser.parse_args()


def embed_count():
    with urllib.request.urlopen(args.mock + "/count", timeout=5) as response:
        return json.load(response)["count"]


for users in args.users.split(","):
    before = embed_count()
    with tempfile.TemporaryDirectory() as folder:
        prefix = os.path.join(folder, "r")
        run = subprocess.run(
            [sys.executable, "-m", "locust", "-f", str(HERE / "locustfile.py"), "--headless", "--only-summary",
             "-u", users, "-r", users, "-t", f"{args.seconds}s", "--host", args.host, "--csv", prefix],
            env={**os.environ, "LOADTEST_MODE": args.mode}, capture_output=True, text=True,
            encoding="utf-8", errors="replace",
        )
        stats = Path(prefix + "_stats.csv")
        if not stats.exists():
            sys.exit(run.stderr[-3000:])
        with stats.open(encoding="utf-8") as file:
            row = next(r for r in csv.DictReader(file) if r["Name"] == "Aggregated")
    print(json.dumps({
        "이름": args.name, "사용자": int(users), "요청": int(row["Request Count"]), "오류": int(row["Failure Count"]),
        "중앙값ms": float(row["50%"]), "95%ms": float(row["95%"]), "초당": round(float(row["Requests/s"]), 1),
        "임베딩": embed_count() - before,
    }, ensure_ascii=False), flush=True)
