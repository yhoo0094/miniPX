"""임베딩 모델의 상품 검색 품질 비교 (표준 라이브러리만 사용)

사용:
  python bench_embedding.py openai                       OpenAI 기준값 측정(OPENAI_API_KEY 필요)
  python bench_embedding.py bge-m3 embeddinggemma ...    Mac mini 모델 측정(SSH 터널 필요)
  python bench_embedding.py --report                     저장된 결과 비교

상품 자료(data/items.json, data/manuals.json)와 결과(data/results/)는 커밋하지 않는다.
"""
import hashlib
import json
import math
import os
import random
import sys
import time
import urllib.request
from pathlib import Path

HERE = Path(__file__).parent
DATA = HERE / "data"
RESULTS = DATA / "results"
OLLAMA = "http://127.0.0.1:11434"
OPENAI_MODEL = "text-embedding-3-small"
TOP_K = 5
MAX_DROP = 0.03        # 합격: Recall@5가 OpenAI보다 3%p 넘게 낮지 않을 것
MAX_SECONDS = 0.3      # 합격: 검색어 1건이 Mac 안에서 0.3초 이내

# 검색어 형식. 앞의 두 가지는 지금 백엔드가 쓰는 형식(상담=그대로, 비슷한 상품=상품명)
QUERY_FORMATS = {"그대로": "{}", "상품명": "상품명: {}"}
# 모델이 권장하는 형식: (검색어, 문서)
RECOMMENDED = {
    "qwen3-embedding": ("Instruct: Given a product search query, retrieve matching products\nQuery:{}", "{}"),
    "embeddinggemma": ("task: search result | query: {}", "title: none | text: {}"),
}


def post(url, body, headers=None):
    request = urllib.request.Request(url, json.dumps(body).encode(),
                                     {"Content-Type": "application/json", **(headers or {})})
    with urllib.request.urlopen(request, timeout=300) as response:
        return json.load(response)


def embed(model, texts):
    """벡터 목록과 처리 시간(초)을 돌려준다. Ollama는 네트워크를 뺀 Mac 안의 시간이다."""
    if model == "openai":
        started = time.perf_counter()
        data = post("https://api.openai.com/v1/embeddings", {"model": OPENAI_MODEL, "input": texts},
                    {"Authorization": "Bearer " + os.environ["OPENAI_API_KEY"]})["data"]
        vectors = [row["embedding"] for row in sorted(data, key=lambda row: row["index"])]
        seconds = time.perf_counter() - started
    else:
        answer = post(OLLAMA + "/api/embed", {"model": model, "input": texts, "truncate": False})
        vectors, seconds = answer["embeddings"], answer["total_duration"] / 1e9
    if len(vectors) != len(texts):
        raise RuntimeError("입력과 벡터의 개수가 다릅니다")
    return [normalize(vector) for vector in vectors], seconds


def normalize(vector):
    length = math.sqrt(sum(value * value for value in vector))
    return [value / length for value in vector]


def search(vector, documents):
    """코사인 유사도가 높은 순서로 (번호, 점수)"""
    scored = [(key, sum(a * b for a, b in zip(vector, other))) for key, other in documents]
    return sorted(scored, key=lambda row: -row[1])


def score(ranking, answer, skip=()):
    """보류 상품을 뺀 순위로 Recall@5와 MRR을 계산한다. 정답이 5개보다 많으면 5개를 만점으로 본다."""
    ranking = [key for key in ranking if key not in skip]
    recall = len(set(ranking[:TOP_K]) & set(answer)) / min(TOP_K, len(answer))
    first = next(index for index, key in enumerate(ranking, 1) if key in answer)
    return recall, 1 / first


def load():
    raw = (HERE / "queries.json").read_bytes()
    questions = json.loads(raw)
    documents = {name: json.loads((DATA / f"{name}.json").read_text("utf-8")) for name in ("items", "manuals")}
    version = hashlib.sha256(raw.replace(b"\r\n", b"\n") + json.dumps(documents, sort_keys=True).encode()).hexdigest()[:12]
    return questions, documents, version


def measure(model):
    questions, documents, version = load()
    embed(model, ["준비"])                       # 모델을 올리는 시간은 측정에서 뺀다
    formats = {name: (query, "{}") for name, query in QUERY_FORMATS.items()}
    recommended = RECOMMENDED.get(model.split(":")[0])
    if recommended:
        formats["권장"] = recommended

    cache, output = {}, {"model": model, "version": version, "formats": {}, "seconds": []}
    for name, (query_format, document_format) in formats.items():
        if document_format not in cache:
            cache[document_format] = {}
            for kind, rows in documents.items():
                vectors = []
                for start in range(0, len(rows), 32):
                    vectors += embed(model, [document_format.format(row["text"]) for row in rows[start:start + 32]])[0]
                cache[document_format][kind] = [(row["id"], vector) for row, vector in zip(rows, vectors)]
        rows = {"items": [], "manuals": []}
        for kind in rows:
            asked = [query_format.format(question["query"]) for question in questions[kind]]
            vectors = []
            if model != "openai" and name == "상품명" and kind == "items":
                for text in asked:                # 응답 시간은 실제 사용처럼 한 건씩 요청해 잰다
                    found, spent = embed(model, [text])
                    vectors += found
                    output["seconds"].append(spent)
            else:
                for start in range(0, len(asked), 32):
                    vectors += embed(model, asked[start:start + 32])[0]
            for question, vector in zip(questions[kind], vectors):
                ranking = search(vector, cache[document_format][kind])
                recall, reciprocal = score([key for key, _ in ranking], question["answer"], question.get("skip", ()))
                rows[kind].append({"type": question.get("type", "매뉴얼"), "query": question["query"], "recall": recall,
                                   "mrr": reciprocal, "top": [[key, round(value, 4)] for key, value in ranking[:30]]})
        output["formats"][name] = rows
        output["dimension"] = len(cache[document_format]["items"][0][1])
        print(f"{model} / {name}: Recall@5 {mean(rows['items'], 'recall'):.3f}, MRR {mean(rows['items'], 'mrr'):.3f}")
    if model != "openai":
        loaded = json.load(urllib.request.urlopen(OLLAMA + "/api/ps", timeout=10))["models"]
        output["memoryMb"] = next((round(row["size"] / 1e6) for row in loaded if row["name"].startswith(model)), None)
        post(OLLAMA + "/api/generate", {"model": model, "keep_alive": 0, "stream": False})   # 다음 모델을 위해 메모리에서 내린다
    RESULTS.mkdir(exist_ok=True)
    (RESULTS / f"{model.replace(':', '_')}.json").write_text(json.dumps(output, ensure_ascii=False), "utf-8")


def mean(rows, key):
    return sum(row[key] for row in rows) / len(rows)


def interval(base, rows):
    """OpenAI와의 Recall@5 차이가 우연히 흔들리는 범위(95%, 문항 재추출)"""
    gaps = [b["recall"] - a["recall"] for a, b in zip(base, rows)]
    rng = random.Random(0)
    samples = sorted(sum(rng.choices(gaps, k=len(gaps))) / len(gaps) for _ in range(2000))
    return samples[50], samples[1949]


def report():
    version = load()[2]
    results = [json.loads(path.read_text("utf-8")) for path in RESULTS.glob("*.json")]
    results = [row for row in results if row["version"] == version]     # 문항이나 자료가 바뀐 옛 결과는 뺀다
    best = {row["model"]: max(row["formats"].items(), key=lambda pair: (mean(pair[1]["items"], "recall"),
                                                                       mean(pair[1]["items"], "mrr"))) for row in results}
    if "openai" not in best:
        sys.exit("OpenAI 기준값을 먼저 측정하세요.")
    base = best["openai"][1]["items"]
    types = list(dict.fromkeys(row["type"] for row in base))
    print("| 모델 | 형식 | Recall@5 | 차이(95% 범위) | MRR | " + " | ".join(types) + " | 매뉴얼 1위 | 시간(중앙/95%) | 메모리 | 차원 | 판정 |")
    print("|" + "---|" * (10 + len(types)))
    for row in sorted(results, key=lambda row: -mean(best[row["model"]][1]["items"], "recall")):
        name, data = best[row["model"]]
        recall, seconds = mean(data["items"], "recall"), sorted(row["seconds"])
        low, high = interval(base, data["items"])
        slow = seconds[int(len(seconds) * 0.95)] if seconds else None
        passed = recall >= mean(base, "recall") - MAX_DROP and (slow is None or slow <= MAX_SECONDS)
        cells = [row["model"], name, f"{recall:.3f}",
                 "기준" if row["model"] == "openai" else f"{(recall - mean(base, 'recall')) * 100:+.1f}%p ({low * 100:+.1f}~{high * 100:+.1f})",
                 f"{mean(data['items'], 'mrr'):.3f}"]
        cells += [f"{mean([q for q in data['items'] if q['type'] == kind], 'recall'):.3f}" for kind in types]
        cells += [f"{sum(q['mrr'] == 1 for q in data['manuals'])}/{len(data['manuals'])}",
                  f"{seconds[len(seconds) // 2]:.3f}/{slow:.3f}초" if seconds else "-",
                  f"{row.get('memoryMb')}MB" if seconds else "-", str(row["dimension"]),
                  "기준" if row["model"] == "openai" else ("합격" if passed else "불합격")]
        print("| " + " | ".join(cells) + " |")


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    arguments = sys.argv[1:]
    if not arguments:
        sys.exit(__doc__)
    for argument in arguments:
        if argument != "--report":
            measure(argument)
    report()
