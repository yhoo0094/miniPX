"""임베딩 모의 서버. Mac mini의 Ollama처럼 한 번에 한 건씩, 건당 약 100ms 걸려 응답한다.

외부 API와 운영 Mac을 부르지 않는다. 벡터는 개발 Qdrant에 저장된 상품 벡터를 쓰며,
같은 검색어에는 항상 같은 벡터를 돌려준다. GET /count는 지금까지 계산한 횟수를 돌려준다.
"""
import argparse
import hashlib
import json
import threading
import time
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

parser = argparse.ArgumentParser()
parser.add_argument("--port", type=int, default=18434)
parser.add_argument("--delay-ms", type=float, default=100)
parser.add_argument("--qdrant", default="http://127.0.0.1:6333")
parser.add_argument("--collection", default="items_qwen3_embedding_4b")
args = parser.parse_args()

request = urllib.request.Request(
    f"{args.qdrant}/collections/{args.collection}/points/scroll",
    json.dumps({"limit": 1000, "with_vector": True, "with_payload": False}).encode(),
    {"Content-Type": "application/json"},
)
with urllib.request.urlopen(request, timeout=20) as response:
    VECTORS = [point["vector"] for point in json.load(response)["result"]["points"]]

lock = threading.Lock()
count = 0


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def reply(self, body):
        data = json.dumps(body).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        self.reply({"count": count})

    def do_POST(self):
        global count
        text = json.loads(self.rfile.read(int(self.headers["Content-Length"])))["input"]
        with lock:  # 모델이 하나라 요청이 몰리면 차례를 기다린다
            time.sleep(args.delay_ms / 1000)
            count += 1
        index = int(hashlib.sha256(text.encode()).hexdigest(), 16) % len(VECTORS)
        self.reply({"data": [{"embedding": VECTORS[index]}]})

    def log_message(self, *_):
        pass


class Server(ThreadingHTTPServer):
    daemon_threads = True
    request_queue_size = 128


print(f"모의 임베딩 서버 시작: 포트 {args.port}, 벡터 {len(VECTORS)}개", flush=True)
Server(("127.0.0.1", args.port), Handler).serve_forever()
