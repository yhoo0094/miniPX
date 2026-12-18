# miniPX 운영 배포 체크리스트

- 작성일: 2026-12-17 (수정: 2026-12-19, 품절 표시·/main 정리·비슷한 상품 검색 추가)
- 배포 대상: `main` 브랜치, 비슷한 상품 검색까지의 기능
- 운영 구성: AWS EC2(Amazon Linux 2023, Nginx + Spring Boot + Redis + Qdrant), AWS RDS(MySQL 8.0)

비밀번호, 토큰, API 키는 이 문서에 적지 않는다. `<...>`는 운영 서버에 맞는 값으로 바꿔 쓴다.

## 먼저 알아둘 것

| 항목 | 내용 |
|---|---|
| 서비스 중단 | DB 변경 중에는 백엔드를 멈춰야 한다 |
| 재로그인 | 배포 후 **모든 사용자가 한 번 다시 로그인**해야 한다 |
| 중지 계정 | 사용여부가 `N`인 계정은 **더 이상 로그인할 수 없다** (전에는 가능했음) |
| DB 변경 | `tb_token` 변경 SQL을 **한 번만** 실행한다. 실행하지 않으면 로그인이 안 된다 |
| Qdrant | 색인이 없거나 Qdrant가 멈춰 있으면 **상품 저장이 실패한다** (전에는 오류가 나도 저장됐음) |
| 상품 색인 | 상품 색인 형식이 바뀌었다. 배포 후 **`upsertAllItem`을 반드시 다시 실행**해야 한다. 하지 않으면 비슷한 상품이 잘 나오지 않는다 |

## 이번에 배포되는 내용

| 커밋 | 내용 |
|---|---|
| `e0e409f` | 상품 목록·장바구니·주문 화면 버그 수정 |
| `782b301` | 프론트엔드 타입 오류 정리 |
| `6b6c0d7` | 상품 저장 후 가격 표시 오류, 상품 중복 등록 수정 |
| `21c6bd5` | 기기별 30일 로그인 유지, 비밀번호 변경·계정 중지 때 로그인 해제 |
| `8c07ab8` | 품절 상품을 흐리게 표시하고 상세 화면에서 장바구니·구매요청 버튼 숨김 |
| `676e4e3` | `/main` 주소를 상품 목록(`/market/itemList`)으로 이동 |
| 비슷한 상품 검색 | 상품 목록 검색 결과 아래에 비슷한 상품 표시, 상품 색인 형식 변경(상품명+분류) |

운영 서버가 이보다 오래된 버전이면 그 사이의 변경 내용도 함께 확인한다.

---

## 1. 배포 전 준비

서비스를 멈추지 않고 미리 할 수 있다.

- [ ] **중지 계정 확인.** 아래 조회 결과 중 계속 써야 하는 계정은 관리자 화면(사용자 관리)에서 사용여부를 `Y`로 바꾼다.

  ```sql
  SELECT U.USER_ID, U.USER_NM
       , (SELECT MAX(L.LOGIN_DTTI) FROM tb_log_login L WHERE L.USER_ID = U.USER_ID AND L.LOGIN_CODE = '01') AS LAST_LOGIN
       , (SELECT MAX(O.ORDER_DTTI) FROM tb_order O WHERE O.USER_SEQ = U.USER_SEQ) AS LAST_ORDER
    FROM tb_user U
   WHERE U.USE_YN = 'N'
   ORDER BY LAST_LOGIN DESC;
  ```

- [ ] **DB 변경 여부 확인.** 결과가 없으면 아직 적용 전이므로 3단계에서 SQL을 실행한다. 결과가 있으면 이미 적용된 것이므로 **다시 실행하지 않는다.**

  ```sql
  SHOW COLUMNS FROM tb_token LIKE 'TOKEN_ID';
  ```

- [ ] **Qdrant 색인 확인** (EC2에서 실행). `items`와 `manuals`가 있는지 본다. 상품 색인(`items`)은 있어도 이번 배포에서 5단계로 다시 만든다. 매뉴얼 색인(`manuals`)은 없을 때만 만든다.

  ```bash
  curl -s http://127.0.0.1:6333/collections
  ```

- [ ] **환경 변수 확인.** 이번에 새로 추가된 것은 없다. 값이 모두 설정돼 있는지만 본다.
  `MPX_DATABASE_URL`, `MPX_DATABASE_USERNAME`, `MPX_DATABASE_PASSWORD`, `JWT_SECRET`, `OPENAI_API_KEY`, `MPX_RESET_PASSWORD`
- [ ] **사용자 공지.** 작업 시간과 "배포 후 다시 로그인해야 한다"는 내용을 알린다.

## 2. 빌드

운영 서버는 메모리가 1GB이므로 개발 PC에서 빌드해 올리는 것을 권장한다. 최신 `main`에서 실행한다.

- [ ] 백엔드 (`backend/server/`). 결과물: `target/MPX-0.0.1-SNAPSHOT.jar`

  ```powershell
  .\mvnw.cmd -DskipTests clean package
  ```

  개발 PC의 `application-dev.properties`는 로컬 설정이지만 운영은 `prod` 프로필을 쓰므로 영향이 없다.

- [ ] 프론트엔드 (`frontend/`). 결과물: `dist/`

  ```powershell
  npm ci
  npx vue-tsc --noEmit
  npm run build
  ```

## 3. 백업과 DB 변경

**순서를 지킨다. 백엔드를 멈춘 뒤 백업하고 SQL을 실행한다.**

- [ ] RDS 스냅샷을 만든다.
- [ ] 운영 중인 jar와 프론트엔드 파일을 다른 이름으로 복사해 둔다. 되돌릴 때 필요하다.
- [ ] 백엔드를 멈춘다.

  ```bash
  sudo systemctl stop <백엔드 서비스명>
  ```

- [ ] `backend/server/db/20261216_tb_token_multi_login.sql`을 **한 번만** 실행한다.

  ```bash
  mysql -h <RDS 주소> -u <DB 사용자> -p mpx < 20261216_tb_token_multi_login.sql
  ```

- [ ] 결과를 확인한다. `TOKEN_ID`의 Key가 `PRI`, `USER_ID`의 Key가 `MUL`이면 정상이다.

  ```sql
  SHOW COLUMNS FROM tb_token;
  ```

SQL이 중간에 실패하면 처음부터 다시 실행하지 않는다. 위 조회로 어디까지 적용됐는지 확인하고, 실패한 문장부터 이어서 실행한다.

## 4. 배포

- [ ] 새 jar를 올리고 백엔드를 시작한다. `prod` 프로필로 실행되는지 확인한다.

  ```bash
  sudo systemctl start <백엔드 서비스명>
  curl -s http://127.0.0.1:8080/actuator/health
  ```

  `{"status":"UP"...}`이 나와야 한다.

- [ ] `dist/` 안의 파일을 Nginx가 제공하는 폴더 `<프론트엔드 경로>`에 올린다.

## 5. Qdrant 색인

**이번 배포는 상품 색인 형식이 바뀌어 상품 색인을 반드시 다시 만든다.** 매뉴얼 색인은 1단계에서 없었을 때만 만든다.
이 버튼은 **기존 색인을 지우고 전체를 다시 만든다.** 상품과 매뉴얼 내용이 OpenAI로 전송되고 API 비용이 조금 생긴다(상품 200개 기준 몇 원).

- [ ] 관리자 계정으로 로그인해 `/admin/adminHome`으로 이동한다.
- [ ] `upsertAllItem`을 누르고 "처리 완료했습니다."가 나올 때까지 기다린다. 상품 200개 기준 1분 정도 걸린다.
- [ ] (매뉴얼 색인이 없을 때만) `upsertAllManual`을 누른다. **반드시 상품을 먼저 한다.** 매뉴얼을 먼저 하면 실패한다.
- [ ] 건수를 확인한다. `points_count`가 사용 중인 상품·매뉴얼 수와 같아야 한다.

  ```bash
  curl -s http://127.0.0.1:6333/collections/items
  curl -s http://127.0.0.1:6333/collections/manuals
  ```

상품이 많으면 Nginx 응답 제한 시간(기본 60초)을 넘겨 화면에 오류가 나올 수 있다. 이때도 서버에서는 계속 처리 중일 수 있으니, 바로 다시 누르지 말고 건수가 늘고 있는지 먼저 확인한다.

## 6. 배포 후 확인

- [ ] 로그인이 된다.
- [ ] 브라우저를 완전히 닫았다가 열어도 로그인이 유지된다.
- [ ] 다른 브라우저에서 같은 계정으로 로그인하고 15분 이상 지나도 양쪽 모두 유지된다.
- [ ] 상품 목록에서 분류를 골랐다가 "전체"로 되돌리면 전체 상품이 나온다.
- [ ] 장바구니에서 수량을 바꾸면 총액이 맞게 바뀐다.
- [ ] 관리자로 상품을 수정해 저장하면 바뀐 가격이 바로 보이고, 상품이 중복으로 생기지 않는다.
- [ ] 상품 이미지와 주문 내역이 정상으로 보인다.
- [ ] AI 상담에서 상품을 물어보면 답이 나온다.
- [ ] `/main` 주소로 들어가면 상품 목록(`/market/itemList`)으로 이동한다.
- [ ] 품절 상품은 목록에서 흐리게 보이고, 상세 화면에 장바구니·구매요청 버튼이 없다.
- [ ] 상품명에 없는 말(예: "과자", "면도기")로 검색하면 아래에 "비슷한 상품"이 나온다.
- [ ] 백엔드 로그에 반복되는 오류가 없다.

## 7. 문제가 생겼을 때

| 증상 | 확인할 것 |
|---|---|
| 아무도 로그인할 수 없음 | 3단계 SQL을 실행했는지 확인 (`TOKEN_ID` 컬럼) |
| 특정 사용자만 "사용이 중지된 계정입니다" | 사용자 관리에서 사용여부를 `Y`로 변경 |
| 상품·매뉴얼 저장 오류 | Qdrant가 실행 중인지, `items`·`manuals` 색인이 있는지, OpenAI 키가 정상인지 확인 |
| 메뉴를 누르면 로그인 화면으로 이동 | Redis가 실행 중인지 확인하고 다시 로그인 |
| "비슷한 상품"이 나오지 않음 | 5단계 `upsertAllItem`을 다시 실행했는지, Qdrant와 OpenAI 키가 정상인지 확인. 이 기능이 실패해도 상품명 검색은 동작한다 |

### 이전 버전으로 되돌리기

1. 백엔드를 멈춘다.
2. DB를 되돌린다. 로그인 정보만 지워지고 주문·상품 데이터는 그대로다. 모든 사용자가 다시 로그인해야 한다.

   ```sql
   TRUNCATE TABLE tb_token;
   ALTER TABLE tb_token
       DROP PRIMARY KEY,
       DROP INDEX IDX_TB_TOKEN_USER_ID,
       DROP COLUMN TOKEN_ID,
       ADD PRIMARY KEY (USER_ID);
   ```

3. 3단계에서 복사해 둔 이전 jar와 프론트엔드 파일로 바꾼다.
4. 백엔드를 시작하고 로그인을 확인한다.
5. 관리자 화면에서 `upsertAllItem`을 다시 실행한다. 상품 색인을 이전 형식으로 되돌려야 AI 상담의 상품 검색이 예전처럼 동작한다.

## 배포 기록

| 배포일 | 커밋 | 담당자 | 결과 / 특이사항 |
|---|---|---|---|
|  |  |  |  |
