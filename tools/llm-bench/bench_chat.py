"""AI 상담 모델 비교

사용:
  python bench_chat.py export                 개발 DB의 상품과 매뉴얼을 data/에 저장(pymysql 필요)
  python bench_chat.py prepare qwen3.5:9b     Mac mini에 모델을 내려받고 상담용 이름(mpx-...)으로 등록
  python bench_chat.py --quick mpx-qwen3.5-9b 앞의 5문항만 측정(속도와 메모리 먼저 확인)
  python bench_chat.py mpx-qwen3.5-9b         전체 측정. 중단하면 다음 실행 때 이어서 한다
  python bench_chat.py openai:모델이름        외부 API 기준값 측정. 요금이 나온다(OPENAI_API_KEY 필요)
  python bench_chat.py --report               저장된 결과 비교

export를 뺀 측정에는 SSH 터널(tools/ollama/Connect-Ollama.ps1)이 필요하다. 상품 검색용 임베딩은 항상 Mac mini를 쓴다.
chat_request.json은 백엔드(OpenAIService)가 실제로 보내는 지시문과 도구 목록이다. 백엔드가 바뀌면 함께 바꾼다.
채점은 단어와 금액만 보는 1차 확인이다. 답변은 data/results/chat_*.md에서 직접 읽고 판단한다.
상품 자료와 결과는 커밋하지 않는다.
"""
import hashlib
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request

from bench_embedding import DATA, HERE, OLLAMA, RECOMMENDED, RESULTS, embed, post, search

EMBEDDING_MODEL = "qwen3-embedding:4b"
CONTEXT = 16384          # Ollama 기본값(4천)은 지시문과 상품 설명이 다 들어가지 않는다
MAX_ROUNDS = 5           # 백엔드와 같은 값
SLOW_SECONDS = 90        # Cloudflare가 100초에 연결을 끊는다
QUICK = 5


# ---------- 준비 ----------
def export():
    import pymysql
    connection = pymysql.connect(host="127.0.0.1", user=os.environ["MPX_DATABASE_USERNAME"],
                                 password=os.environ["MPX_DATABASE_PASSWORD"], database="mpx",
                                 charset="utf8mb4", cursorclass=pymysql.cursors.DictCursor)
    code = "(SELECT CODE_DETAIL_NM FROM tb_code_detail WHERE CODE_GROUP = '{}' AND CODE_DETAIL = T1.{})"
    with connection.cursor() as cursor:
        # 항목 이름은 AiMapper.xml의 aiGetItemList와 같아야 한다
        cursor.execute(f"""
            SELECT T1.ITEM_SEQ AS "상품일련번호", T1.ITEM_NM AS "상품명", T1.PRICE AS "낱개가격", T1.UNIT AS "판매단위"
                 , T1.PRICE * T1.UNIT AS "단위가격"
                 , {code.format('ITEM_TYPE_CODE', 'ITEM_TYPE_CODE')} AS "상품분류"
                 , {code.format('ITEM_DTL_TYPE_CODE', 'ITEM_DTL_TYPE_CODE')} AS "상품상세분류"
                 , T1.SOLD_OUT_YN AS "품절여부"
                 , ROUND(IFNULL((SELECT SUM(CNT) FROM tb_order WHERE ITEM_SEQ = T1.ITEM_SEQ AND ORDER_STATUS_CODE = '11'), 0) / T1.UNIT) AS "판매량"
                 , T1.FST_REG_DTTI AS "등록일", T1.RMRK AS "상품상세정보"
              FROM tb_item T1 WHERE T1.USE_YN = 'Y' ORDER BY T1.ITEM_NM""")
        items = cursor.fetchall()
        cursor.execute(f"""
            SELECT T1.MANUAL_SEQ AS "매뉴얼일련번호", T1.MANUAL_TITLE AS "매뉴얼제목", T1.MANUAL_CONTENT AS "매뉴얼내용"
                 , {code.format('MANUAL_DVCD', 'MANUAL_DVCD')} AS "매뉴얼구분"
              FROM tb_manual T1 WHERE T1.USE_YN = 'Y'""")
        manuals = cursor.fetchall()
    for row in items:
        row["판매량"] = int(row["판매량"])
        row["등록일"] = int(row["등록일"].timestamp() * 1000)
    data = {"items": [clean(row) for row in items], "manuals": [clean(row) for row in manuals]}
    (DATA / "chat.json").write_text(json.dumps(data, ensure_ascii=False), "utf-8")
    print(f"상품 {len(items)}건, 매뉴얼 {len(manuals)}건 저장")


def clean(row):
    return {key: value for key, value in row.items() if value is not None}     # 백엔드도 빈 값은 보내지 않는다


def prepare(model):
    name = "mpx-" + model.replace(":", "-")
    print(f"{model} 내려받는 중(수 GB)")
    request = urllib.request.Request(OLLAMA + "/api/pull", json.dumps({"model": model}).encode())
    last = None
    with urllib.request.urlopen(request, timeout=600) as response:
        for line in response:
            state = json.loads(line)
            if "error" in state:
                sys.exit(state["error"])
            done = f"{state.get('completed', 0) * 10 // state['total'] * 10}%" if state.get("total") else ""
            if (state["status"], done) != last:
                last = (state["status"], done)
                print(" ", state["status"], done, flush=True)
    post(OLLAMA + "/api/create", {"model": name, "from": model, "parameters": {"num_ctx": CONTEXT}, "stream": False})
    print(f"등록 완료: {name} (한 번에 읽는 길이 {CONTEXT})")


# ---------- 백엔드의 도구와 같은 동작 ----------
class Tools:
    def __init__(self, data):
        self.items, self.manuals = data["items"], data["manuals"]
        query, document = RECOMMENDED["qwen3-embedding"]
        self.query = query
        item_text = [f"상품명: {r['상품명'].strip()} / 분류: {r.get('상품분류', '')} > {r.get('상품상세분류', '')}" for r in self.items]
        manual_text = [f"manualTitle:{r['매뉴얼제목']} | manualDvcdNm:{r.get('매뉴얼구분', '')} | manualContent:{r['매뉴얼내용']}" for r in self.manuals]
        vectors = []
        texts = [document.format(text) for text in item_text + manual_text]
        for start in range(0, len(texts), 32):
            vectors += embed(EMBEDDING_MODEL, texts[start:start + 32])[0]
        self.item_vectors, self.manual_vectors = vectors[:len(self.items)], vectors[len(self.items):]

    def call(self, name, args):
        try:
            if name == "AiGetItemList":
                found = item_list(self.items, args)
                if not found and (args.get("itemType") or "").strip():
                    found = item_list(self.items, {**args, "itemType": None})
                return found
            if name == "AiGetDetailItemList":
                rows, vectors = self.items, self.item_vectors
            elif name == "AiGetManualList":
                rows, vectors = self.manuals, self.manual_vectors
            else:
                return {"error": f"Unknown tool name: {name}", "hint": "Use one of the registered tools only."}
            ranking = search(embed(EMBEDDING_MODEL, [self.query.format(args["userQuery"])])[0][0], list(enumerate(vectors)))[:30]
            return [{**rows[index], "score": round(value, 7)} for index, value in ranking
                    if rows[index].get("품절여부") != "Y"][:15]
        except OSError as error:                    # 임베딩 연결 문제는 모델 점수에 넣지 않고 멈춘다
            sys.exit(f"임베딩을 쓸 수 없어 멈춥니다: {error}")
        except Exception as error:
            return {"error": "Tool execution failed", "tool": name, "message": str(error)}


def item_list(items, args):
    name, kind, sort = args.get("itemNm"), args.get("itemType"), args.get("sort")
    found = [row for row in items
             if (not args.get("itemSeq") or row["상품일련번호"] == args["itemSeq"])
             and (not name or name.lower() in row["상품명"].lower() or row.get("상품상세분류") == name)
             and (not kind or row.get("상품분류") == kind)
             and (args.get("excludeSoldOut") is False or row["품절여부"] == "N")]
    keys = {"단위가격_오름차순": lambda row: row["단위가격"], "단위가격_내림차순": lambda row: -row["단위가격"],
            "등록일_내림차순": lambda row: -row["등록일"], "판매량_내림차순": lambda row: -row["판매량"]}
    if sort in keys:
        found.sort(key=keys[sort])                  # 자료가 상품명 순이라 값이 같으면 상품명 순이 유지된다
    limit, offset = args.get("limit"), args.get("offset") or 0
    if limit is not None:
        if limit < 0 or offset < 0:
            raise ValueError("LIMIT에 음수를 쓸 수 없습니다")
        found = found[offset:offset + limit]
    return [{key: value for key, value in row.items() if key != "상품상세정보"} for row in found]


# ---------- 측정 ----------
def respond(model, inputs, base):
    body = {**base, "input": inputs}
    if model.startswith("openai:"):
        return post("https://api.openai.com/v1/responses", {**body, "model": model.split(":", 1)[1]},
                    {"Authorization": "Bearer " + os.environ["OPENAI_API_KEY"]})
    return post(OLLAMA + "/v1/responses", {**body, "model": model})


def ask(model, question, tools, base):
    inputs = [{"role": role, "content": text} for role, text in question.get("history", [])]
    inputs.append({"role": "user", "content": [{"type": "input_text", "text": question["question"]}]})
    calls, seen, tokens, longest = [], [], [0, 0], 0
    started = time.perf_counter()
    answer, error = "", None
    try:
        for _ in range(MAX_ROUNDS):
            response = respond(model, inputs, base)
            usage = response.get("usage") or {}
            tokens[0] += usage.get("input_tokens", 0)
            tokens[1] += usage.get("output_tokens", 0)
            longest = max(longest, usage.get("input_tokens", 0) + usage.get("output_tokens", 0))
            wanted = [item for item in response["output"] if item["type"] == "function_call"]
            inputs += response["output"]
            if not wanted:
                texts = [part["text"] for item in response["output"] if item["type"] == "message"
                         for part in item["content"] if part["type"] == "output_text"]
                answer = texts[-1] if texts else ""
                break
            for item in wanted:
                try:
                    args = json.loads(item["arguments"])
                except ValueError:
                    args = None
                result = tools.call(item["name"], args) if isinstance(args, dict) else {"error": "Tool execution failed"}
                calls.append({"name": item["name"], "arguments": item["arguments"],
                              "result": result if isinstance(result, dict) else f"{len(result)}건"})
                if isinstance(result, list):
                    seen += result
                inputs.append({"type": "function_call_output", "call_id": item["call_id"],
                               "output": json.dumps(result, ensure_ascii=False)})
        else:
            error = f"도구를 {MAX_ROUNDS}번 불러도 답하지 못함"
    except urllib.error.HTTPError as problem:
        error = f"HTTP {problem.code}: {problem.read().decode('utf-8', 'replace')[:300]}"
    except TimeoutError:
        error = "300초 안에 응답하지 않음"
    row = {"type": question["type"], "question": question["question"], "answer": answer, "calls": calls, "error": error,
           "seconds": round(time.perf_counter() - started, 1), "tokens": tokens, "longest": longest}
    row["problems"] = check(question, row, seen)
    return row


def check(question, row, seen):
    if row["error"]:
        return ["오류"]
    if not row["answer"].strip():
        return ["빈 답변"]
    answer, problems = re.sub(r"(?<=\d),(?=\d{3})", "", row["answer"]), []
    used = {call["name"] for call in row["calls"]}
    if question["tools"] and not used & set(question["tools"]):
        problems.append("도구 선택")
    missing = [word for word in question.get("all", []) if word not in answer]
    if missing or ("any" in question and not any(word in answer for word in question["any"])):
        problems.append("내용")
    if any(word in answer for word in question.get("none", [])):
        problems.append("내용")
    # 답변의 금액이 조회 결과, 앞 대화, 질문 어디에도 없으면 지어낸 것으로 본다
    given = " ".join([question["question"]] + [text for _, text in question.get("history", [])])
    known = {int(number) for number in re.findall(r"\d+", re.sub(r"(?<=\d),(?=\d{3})", "", given))} | set(question.get("calc", []))
    known |= {item[key] for item in seen for key in ("낱개가격", "단위가격") if key in item}
    if any(int(number) not in known for number in re.findall(r"(\d+)\s*원", answer)):
        problems.append("금액")
    if re.search(r"[\u4e00-\u9fff\u3040-\u30ff]", answer):
        problems.append("다른 언어")
    if row["seconds"] > SLOW_SECONDS:
        problems.append("시간 초과")
    return list(dict.fromkeys(problems))


def version():
    raw = b"".join((HERE / name).read_bytes().replace(b"\r\n", b"\n") for name in ("chat_request.json", "chat_questions.json"))
    return hashlib.sha256(raw + (DATA / "chat.json").read_bytes()).hexdigest()[:12]


def loaded():
    with urllib.request.urlopen(OLLAMA + "/api/ps", timeout=10) as response:
        return [{"name": row["name"], "gb": round(row["size"] / 1e9, 1), "gpu": round(100 * row["size_vram"] / row["size"]),
                 "context": row.get("context_length")} for row in json.load(response)["models"]]


def measure(model, quick):
    base = json.loads((HERE / "chat_request.json").read_text("utf-8"))
    questions = json.loads((HERE / "chat_questions.json").read_text("utf-8"))
    path = RESULTS / f"chat_{re.sub(r'[^0-9A-Za-z._-]', '_', model)}.json"
    RESULTS.mkdir(exist_ok=True)
    output = {"model": model, "version": version(), "rows": []}
    if path.exists():
        saved = json.loads(path.read_text("utf-8"))
        if saved["version"] == output["version"]:
            output = saved                          # 중단한 곳부터 이어서 측정한다
    targets = questions[:QUICK] if quick else questions
    if len(output["rows"]) >= len(targets):
        print(f"{model}: 이미 측정했습니다. 다시 재려면 {path.name}을 지우세요.")
        return
    local = not model.startswith("openai:")
    tools = Tools(json.loads((DATA / "chat.json").read_text("utf-8")))
    if local:                                       # 처음 올리는 시간은 따로 잰다
        started = time.perf_counter()
        respond(model, [{"role": "user", "content": "안녕"}], {"max_output_tokens": 16})
        output["loadSeconds"] = round(time.perf_counter() - started, 1)
    for index in range(len(output["rows"]), len(targets)):
        row = ask(model, targets[index], tools, base)
        output["rows"].append(row)
        if local:
            output["loaded"] = loaded()
        path.write_text(json.dumps(output, ensure_ascii=False, indent=1), "utf-8")
        print(f"{index + 1:2}/{len(targets)} {row['seconds']:5.1f}초 {', '.join(row['problems']) or '통과':<10} {row['question']}", flush=True)
    write_answers(path, output)
    if local:
        post(OLLAMA + "/api/generate", {"model": model, "keep_alive": 0, "stream": False})   # 상담 모델만 내린다


def write_answers(path, output):
    lines = [f"# {output['model']} 답변", ""]
    for index, row in enumerate(output["rows"], 1):
        lines += [f"## {index}. {row['question']}", "",
                  f"- 자동 확인: {', '.join(row['problems']) or '통과'} / {row['seconds']}초", *(
                      f"- 도구: {call['name']} {call['arguments']} → {call['result']}" for call in row["calls"]), "",
                  row["error"] or row["answer"], ""]
    path.with_suffix(".md").write_text("\n".join(lines), "utf-8")


def report():
    if not (DATA / "chat.json").exists():
        sys.exit("먼저 export를 실행하세요.")
    results = [json.loads(path.read_text("utf-8")) for path in RESULTS.glob("chat_*.json")]
    current = version()
    results = [row for row in results if row["version"] == current and row["rows"]]   # 질문이나 자료가 바뀐 옛 결과는 뺀다
    if not results:
        sys.exit("비교할 결과가 없습니다.")
    kinds = ["도구 선택", "내용", "금액", "다른 언어", "시간 초과", "오류", "빈 답변"]
    print("| 모델 | 통과 | " + " | ".join(kinds) + " | 시간(중앙/최대) | 처음 올리기 | 최대 토큰 | 메모리 |")
    print("|" + "---|" * (6 + len(kinds)))
    for result in sorted(results, key=lambda row: -sum(not r["problems"] for r in row["rows"]) / len(row["rows"])):
        rows = result["rows"]
        seconds = sorted(row["seconds"] for row in rows)
        memory = ", ".join(f"{m['name']} {m['gb']}GB(GPU {m['gpu']}%)" for m in result.get("loaded", []))
        cells = [result["model"], f"{sum(not row['problems'] for row in rows)}/{len(rows)}"]
        cells += [str(sum(kind in row["problems"] for row in rows)) for kind in kinds]
        cells += [f"{seconds[len(seconds) // 2]:.1f}/{seconds[-1]:.1f}초",
                  f"{result['loadSeconds']}초" if "loadSeconds" in result else "-",
                  str(max(row["longest"] for row in rows)), memory or "-"]
        print("| " + " | ".join(cells) + " |")


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    arguments = sys.argv[1:]
    if not arguments:
        sys.exit(__doc__)
    if arguments[0] == "export":
        export()
    elif arguments[0] == "prepare":
        for argument in arguments[1:]:
            prepare(argument)
    else:
        for argument in arguments:
            if not argument.startswith("--"):
                measure(argument, "--quick" in arguments)
        report()
