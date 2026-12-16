# miniPX

군마트(PX) 상품 주문을 관리하는 웹 서비스. 상품 조회 → 장바구니 → 주문 흐름에 관리자 기능과 AI 상담사가 붙어 있다.
서비스 소개는 `README.md`, 요구사항·화면·테이블 명세는 `산출물/`(PDF)을 참고한다.

## 작업 규칙

- 사용자에게는 한국어로 답한다. 코드 주석과 화면 문구도 한국어로 쓴다.
- `main`에서 직접 작업하지 않고 브랜치를 만든다. 커밋과 푸시는 사용자가 요청할 때만 한다.
- 아래 두 파일은 PC마다 값이 다른 로컬 설정이다. 변경 상태로 남아 있는 것이 정상이므로 커밋하거나 되돌리지 않는다. 스테이징은 `git add -A` 대신 파일을 지정해서 한다.
  - `backend/server/src/main/resources/application-dev.properties`
  - `tools/migration/config_example.yaml`
- 비밀번호, 토큰, API 키는 코드나 문서에 적지 않는다. 환경 변수로만 받는다.
- 요청받은 범위만 수정한다. 관련 없는 파일의 포맷이나 주석은 건드리지 않는다.

## 구조

| 경로 | 내용 |
|---|---|
| `frontend/` | Vue 3 + TypeScript + Vite + Pinia |
| `backend/server/` | Spring Boot 3.5, Java 17, Maven, MyBatis(일부 JPA), MySQL, Redis |
| `tools/migration/` | Python ETL 마이그레이션 스크립트 |
| `ignore/` | Git에서 제외된 로컬 자료. 작업 대상이 아니다 |

화면과 API는 `market`(상품·장바구니·주문), `info`(매뉴얼·비밀번호), `admin`(관리·로그), `common`으로 나뉜다. 프론트엔드 `pages/`와 백엔드 `controller`·`service`·`mapper`가 같은 구분을 쓴다.

## 실행과 검증

프론트엔드 (`frontend/`에서 실행):

```powershell
npm run dev                  # http://localhost:5173, /api 요청은 localhost:8080으로 프록시
npm run build                # 타입 검사는 하지 않는다
npx vue-tsc --noEmit         # 타입 검사
```

백엔드 (`backend/server/`에서 실행):

```powershell
.\mvnw.cmd -DskipTests compile
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

- `dev` 프로필이 필요하다. 이미지 저장 경로가 프로필별 설정 파일에만 있다.
- MySQL과 Redis(기본 `localhost:6379`)가 필요하다. AI 상담 기능은 Qdrant(기본 `127.0.0.1:6333`)도 쓴다.
- 필요한 환경 변수: `MPX_DATABASE_URL`, `MPX_DATABASE_USERNAME`, `MPX_DATABASE_PASSWORD`, `JWT_SECRET`, `OPENAI_API_KEY`, `MPX_RESET_PASSWORD`
- 자동 테스트는 사실상 없다. 프론트엔드는 테스트가 없고, 백엔드는 DB 등이 필요한 `contextLoads` 하나뿐이다. 수정 후에는 빌드와 타입 검사를 돌리고, 화면 동작은 직접 확인한다.
- `vue-tsc`에는 기존 오류가 있다(2026-12-16 기준 17건). 새 오류를 늘리지 않는다.

## 프론트엔드 규칙

- `<script setup lang="ts">`를 쓰고, `src`는 `@/`로 import한다.
- 입력, 버튼, 드롭다운 등은 `components/common/Base*.vue`를 먼저 쓴다.
- API는 `@/plugins/axios`의 `api`로 호출한다. baseURL이 `/api`이고, 401이면 토큰을 재발급해 재시도한다. `axios`를 직접 쓰지 않는다.
- 응답은 `ApiResponse<T>` 타입으로 받고, 성공 여부는 `RESULT === Constant.RESULT_SUCCESS`로 판단한다. 실패 문구는 `OUT_RESULT_MSG`에 있다.
- 로딩은 `uiStore.showLoading()` / `hideLoading()`을 쓰고 `finally`에서 닫는다. 결과 안내는 `BaseToast`로 한다.
- 공통코드는 `getCodeList('코드그룹')`으로 조회한다.
- `v-html`에는 DOMPurify를 거친 값만 넣는다(`utils/useMarkdown.ts` 참고).
- 화면 권한은 `userStore.currentAuthLv`로 확인한다. 등록·수정 버튼은 2 이상일 때 보인다.

### 화면 추가

`router/index.ts`에는 기본 화면만 있다. 나머지 메뉴는 로그인 응답의 `mnuList`를 받아 `stores/menuStore.ts`가 라우트로 등록하고, `pages/{compntPath}/{compntNm}.vue`를 불러온다. 메뉴에 나오는 화면을 추가하려면 DB 메뉴 데이터도 필요하다.

## 백엔드 규칙

- 흐름은 Controller → Service → `SqlSessionTemplate` → `resources/mapper/**/*.xml`이다. Mapper 인터페이스는 만들지 않고 `com.mpx.minipx.mapper.XxxMapper.쿼리ID` 문자열로 호출한다.
- 업무 API는 `@PostMapping`과 `Map<String, Object>` 입출력이 기본이다. 결과는 `Constant.RESULT`, `OUT_DATA`, `OUT_RESULT_MSG` 키에 담는다.
- `userSeq`는 요청 값을 믿지 않고 쿠키의 `accessToken`에서 꺼내 `inData`에 넣는다.
- 조회 쿼리는 `resultType="camelCaseMap"`을 써서 `ITEM_SEQ`를 `itemSeq`로 바꾼다.
- SQL 값은 `#{}`로 바인딩한다. 컬럼 옆에 한글 설명 주석을 단다.
- 여러 건을 함께 바꾸는 메소드에는 `@Transactional`을 붙인다.
- 메소드에는 기존 형식의 주석(`@메소드명`, `@작성자`, `@생성일`, `@설명`)을 단다.

## 도메인 메모

- 금액: `price`는 개당 가격, `unit`은 판매단위, `unitPrice`는 `price * unit`이다.
- 장바구니의 `cnt`는 낱개 수량, `unitCnt`는 `cnt / unit`이다.
- 주문 구분(`orderDvcd`): `01` 등록 상품, `02` 신규상품 주문
- 주문 상태: `01` 구매요청, `02` 배송중, `03` 미결제, `04` 송금완료, `11` 구매완료, `12` 품절, `91` 취소
