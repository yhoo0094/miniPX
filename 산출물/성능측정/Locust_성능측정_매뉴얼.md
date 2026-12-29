# Locust 성능 측정 매뉴얼

상품 목록의 '비슷한 상품' 검색이 여러 명이 동시에 쓸 때 얼마나 빠른지 재는 방법이다.
개발 PC(Windows, PowerShell)에서 처음부터 따라 할 수 있게 적었다. 준비가 끝나면 측정 한 번에 약 2분 걸린다.

- 측정 도구: `tools/load-test/`
- 지난 측정 결과: 같은 폴더의 `miniPX_상품검색_성능개선_결과.pptx`

## 1. Locust란

Locust는 가상 사용자를 여러 명 만들어 서버에 동시에 요청을 보내고 응답 시간을 재는 Python 도구다.

```
Locust ──검색 요청──▶ 측정용 백엔드 ──▶ 모의 임베딩 서버
(가상 사용자)          (포트 18080)       (포트 18434)
                          │
                          └──▶ MySQL · Redis 15번 DB · Qdrant
```

- **측정용 백엔드:** 평소 쓰는 8080 백엔드와 따로 띄운다.
- **모의 임베딩 서버:** OpenAI나 운영 Mac 대신 응답한다. 한 번에 한 건씩, 건당 0.1초 걸린다. 비용이 들지 않고 운영에 영향을 주지 않는다.

> **운영 서버에는 실행하지 않는다.** 실제 사용자의 검색이 느려진다.

## 2. 처음 한 번만: 설치

Python이 필요하다(3.12에서 확인). Locust는 프로젝트 밖에 설치한다.

```powershell
python -m venv "$HOME\locust-venv"
```

```powershell
& "$HOME\locust-venv\Scripts\python.exe" -m pip install locust==2.49.0
```

버전이 나오면 설치된 것이다.

```powershell
& "$HOME\locust-venv\Scripts\python.exe" -m locust --version
```

## 3. 측정 준비

MySQL, Redis, Qdrant가 실행 중이어야 하고, 개발 Qdrant에 상품이 색인되어 있어야 한다.
PowerShell 창을 **3개** 열고, 창마다 프로젝트 폴더(`miniPX`)에서 시작한다.

### 창 1: 모의 임베딩 서버

```powershell
cd tools\load-test
python mock_embedding.py
```

`모의 임베딩 서버 시작: 포트 18434, 벡터 …개`가 나오면 그대로 둔다.

### 창 2: 측정용 백엔드

평소 백엔드 실행에 쓰는 환경 변수(`MPX_DATABASE_URL`, `JWT_SECRET` 등)가 이 창에도 있어야 한다.
IntelliJ 실행 설정에만 넣어 두었다면 이 창에서는 보이지 않으므로 따로 등록한다.

```powershell
cd backend\server
$env:EMBEDDING_PROVIDER = "ollama"
$env:OLLAMA_BASE_URL = "http://127.0.0.1:18434"
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev" "-Dspring-boot.run.arguments=--server.port=18080 --spring.data.redis.database=15 --spring.jpa.show-sql=false"
```

### 창 3: 측정

먼저 백엔드가 준비되었는지 본다. `UP`이 나와야 한다.

```powershell
(Invoke-RestMethod http://127.0.0.1:18080/actuator/health).status
```

다음으로 로그인 토큰을 넣는다. 8080 백엔드와 측정용 백엔드의 `JWT_SECRET`이 같으면 평소 화면의 토큰을 그대로 쓸 수 있다.

1. 브라우저에서 `http://localhost:5173`에 로그인한다.
2. `F12` → **애플리케이션(Application)** → **쿠키(Cookies)** → `http://localhost:5173`을 연다.
3. `accessToken`의 값을 복사한다.
4. 아래 명령을 실행하고 붙여 넣는다. 이 창을 닫으면 사라진다.

```powershell
$env:LOADTEST_TOKEN = Read-Host "accessToken"
```

> 토큰은 로그인한 사람과 같은 권한을 가진다. 파일이나 메신저에 남기지 않는다.
> 토큰은 발급된 지 **15분** 뒤 만료된다. 4번의 비교를 모두 하면 5~6분 걸리므로, 재기 직전에 다시 로그인해 새 토큰을 복사한다.

이제 측정 폴더로 이동한다.

```powershell
cd tools\load-test
```

## 4. 측정 실행

`run.py`가 동시 사용자 1명, 10명, 30명을 30초씩 차례로 잰다.

```
python run.py 이름 방식
```

| 방식 | 검색어 | 알 수 있는 것 |
|---|---|---|
| `repeat` | 정해진 30개를 반복 | 캐시가 잘 쓰일 때의 속도 |
| `unique` | 매번 처음 나오는 검색어 | 캐시 효과가 없을 때의 속도 |

'이름'은 결과를 구분하는 표시이며 자유롭게 적는다.

### 캐시 전후 비교 순서

**① 캐시 없음.** 관리자홈에서 '비슷한 상품 검색 캐시'를 **끄고** 실행한다.

```powershell
& "$HOME\locust-venv\Scripts\python.exe" run.py 캐시없음 repeat
```

**② 처음 나온 검색어.** 관리자홈에서 캐시를 **켜고** 실행한다.

```powershell
& "$HOME\locust-venv\Scripts\python.exe" run.py 처음검색 unique
```

**③ 반복 검색어.** 검색어 30개를 먼저 저장해 두고(예열) 실행한다. 예열 결과는 버린다.

```powershell
& "$HOME\locust-venv\Scripts\python.exe" run.py 예열 repeat --users 10 --seconds 20
```

```powershell
& "$HOME\locust-venv\Scripts\python.exe" run.py 반복검색 repeat
```

> 캐시 설정은 DB에 저장된다. 같은 DB를 쓰는 다른 백엔드에도 적용되므로 측정이 끝나면 **켜진 상태인지 확인**한다.

### 조건 바꾸기

| 옵션 | 기본값 | 설명 |
|---|---|---|
| `--users` | `1,10,30` | 동시 사용자 수. 쉼표로 여러 개를 적는다 |
| `--seconds` | `30` | 조건마다 재는 시간(초) |
| `--host` | `http://127.0.0.1:18080` | 측정할 백엔드 주소 |

모의 서버의 계산 시간은 창 1에서 `python mock_embedding.py --delay-ms 200`처럼 바꾼다.

## 5. 결과 읽기

조건마다 한 줄씩 나온다.

```
{"이름": "반복검색", "사용자": 10, "요청": 190, "오류": 0, "중앙값ms": 46.0, "95%ms": 58.0, "초당": 19.0, "임베딩": 2}
```

| 항목 | 뜻 | 보는 법 |
|---|---|---|
| 요청 | 보낸 검색 수 | 너무 적으면(수십 건 이하) 시간을 늘려 다시 잰다 |
| 오류 | 실패한 검색 수 | **0이 아니면 그 결과는 쓰지 않는다** |
| 중앙값ms | 절반의 검색이 이 시간 안에 끝남 | 보통 사용자가 느끼는 속도 |
| 95%ms | 100건 중 95건이 이 시간 안에 끝남 | 느린 편인 검색의 속도 |
| 초당 | 1초에 처리한 검색 수 | 사용자가 늘어도 그대로면 한계에 닿은 것이다 |
| 임베딩 | 검색어를 새로 계산한 횟수 | 캐시가 잘 쓰이면 0에 가깝다 |

- 가상 사용자는 응답을 받고 0.5초 쉰 뒤 다시 검색한다. 그래서 '초당'은 1명일 때 2건을 넘지 않는다.
- 개발 PC에서 모의 서버로 잰 값이므로 **운영 속도가 아니다.** 같은 PC에서 전후를 비교하는 데 쓴다.
- 다른 프로그램이 바쁘면 값이 흔들린다. 중요한 비교는 두세 번 재서 비슷한지 본다.

## 6. 그래프로 보기

### 웹 화면

실시간 그래프를 보면서 사용자 수를 바꿀 수 있다. 창 3에서 실행한다.

```powershell
$env:LOADTEST_MODE = "repeat"
& "$HOME\locust-venv\Scripts\python.exe" -m locust -f locustfile.py --host http://127.0.0.1:18080
```

1. 브라우저에서 `http://localhost:8089`를 연다(`127.0.0.1`로는 열리지 않을 수 있다).
2. 사용자 수와 초당 늘릴 사용자 수를 넣고 시작한다.
3. 끝나면 화면에서 중지하고, 창 3에서 `Ctrl+C`를 누른다.

### HTML 보고서

그래프가 든 파일로 남긴다. 아래는 10명으로 30초 재는 예다.

```powershell
$env:LOADTEST_MODE = "repeat"
& "$HOME\locust-venv\Scripts\python.exe" -m locust -f locustfile.py --headless --only-summary -u 10 -r 10 -t 30s --host http://127.0.0.1:18080 --html "$HOME\locust-report.html"
```

## 7. 끝난 뒤 정리

1. 창 1과 창 2에서 `Ctrl+C`로 종료하고 창 3을 닫는다.
2. 관리자홈에서 캐시가 켜져 있는지 확인한다.
3. 측정 요청은 개발 DB의 `tb_log_req`에 `IP = 'loadtest'`로 남는다. 필요하면 건수를 확인한 뒤 지운다.

```sql
SELECT COUNT(*) FROM tb_log_req WHERE IP = 'loadtest';
-- DELETE FROM tb_log_req WHERE IP = 'loadtest';
```

Redis 15번 DB에 남은 검색 결과는 하루, 임베딩 값은 30일 뒤 자동으로 지워진다.

## 8. 문제가 생겼을 때

| 증상 | 원인과 해결 |
|---|---|
| 오류 수가 요청 수와 같다 | 토큰이 잘못되었거나 만료되었다. 3번의 토큰 넣기를 다시 한다. 그래도 같으면 두 백엔드의 `JWT_SECRET`이 같은지 본다 |
| `run.py`가 `URLError`로 멈춘다 | 창 1의 모의 서버가 꺼져 있다 |
| 모의 서버가 시작하자마자 멈춘다 | Qdrant가 꺼져 있거나 `items_qwen3_embedding_4b` 색인이 없다 |
| 백엔드가 시작하지 않는다 | 창 2에 환경 변수가 없거나 18080 포트를 다른 프로그램이 쓰고 있다 |
| `repeat`인데 임베딩 횟수가 계속 늘어난다 | 관리자홈에서 캐시가 꺼져 있거나, 예열을 하지 않았거나, Redis가 꺼져 있다 |
| `No module named locust` | 설치한 가상환경의 Python(`$HOME\locust-venv`)으로 실행하지 않았다 |

## 9. 꼭 지킬 것

- 측정용 백엔드(18080)로 **상품을 등록·수정하거나 재색인하지 않는다.** 모의 서버가 만든 가짜 값이 개발 색인에 저장되어 검색이 틀어진다.
- 창 2의 환경 변수는 그 창에만 적용된다. 평소 백엔드는 다른 창이나 IntelliJ에서 실행한다.
- 운영 주소를 `--host`에 넣지 않는다.
