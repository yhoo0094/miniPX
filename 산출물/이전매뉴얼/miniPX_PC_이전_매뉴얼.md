# miniPX 개발환경 PC 이전 매뉴얼

> **대상**: Windows 11 → Windows 11 / miniPX 프로젝트  
> **기록 기준**: 2026-12-04, 실제 이전 및 실행 성공 내역  
> **최종 검증**: IntelliJ Spring Boot(`dev`) 기동 성공, Vue 프론트엔드 접속 및 로그인 성공  
> **프로젝트**: https://github.com/yhoo0094/miniPX

## 0. 문서 사용법 및 주의사항

이 문서는 이번에 실제 수행한 PC 이전 과정을 재현하기 위한 매뉴얼이다. **기존 PC**와 **새 PC**의 실행 위치를 구분하며, 버전·경로는 이번 이전에서 확인된 값을 사용한다. 운영환경이나 다른 PC에 그대로 복사할 때는 경로, 비밀번호, 애플리케이션 설정을 다시 확인한다.

- **비밀정보**: DB 비밀번호, JWT 비밀키, API 키는 Git·문서·채팅에 기록하지 않는다. 예시의 `<비밀번호>`는 실제 입력 시 치환한다.
- **DB 백업 정책**: `mpx`의 전체 스키마(26개 테이블)는 이전하되, `tb_log_login`, `tb_log_req`의 데이터는 이전하지 않는다.
- **Qdrant·Redis 데이터**: 기존 Docker 컨테이너 데이터는 이전하지 않고 새 인스턴스를 구성한다.
- **환경변수**: IntelliJ 재시작 전에는 Windows 사용자 환경변수 변경이 반영되지 않을 수 있다.
- **버전 고정**: Docker 이미지 `latest`는 시점에 따라 달라진다. 정확한 재현이 필요하면 실제 이미지 버전을 고정한다.

## 1. 완료 상태 요약

| 구성 | 이전 시 확인한 버전 / 설정 | 완료 검증 |
|---|---|---|
| OS | Windows 11 → Windows 11 | 완료 |
| PC 이름 | `SM-TAB` | 변경 완료 |
| Git | 2.56.1 | 저장소 복제 완료 |
| JDK | OpenJDK 17 (`C:\JAVA\jdk-17`) | `java`, `javac` 확인 |
| Maven | 프로젝트 Maven Wrapper(`mvnw.cmd`) | `clean compile` 성공 |
| IDE | IntelliJ IDEA | Spring Boot 실행 성공 |
| VS Code | 1.147.0 | 프론트엔드 개발환경 확인 |
| Node.js | 20.17.0 / npm 10.8.2 | `npm ci`, `npm run build`, `npm run dev` 성공 |
| MySQL | 8.0.36 / `mpx` | 26개 테이블 및 데이터 건수 대조 |
| Docker Desktop | 4.101.0 / WSL2 엔진 | 컨테이너 실행 성공 |
| Redis | `redis:7`, `dev-redis`, 6379 | `PONG` |
| Qdrant | `qdrant/qdrant:latest`, 6333/6334 | `/collections` → `ok` |
| 백엔드 | Spring Boot 3.5.0, `dev` 프로파일 | 실행 성공 |
| 프론트엔드 | Vue 3 / Vite | 화면 표시·로그인 성공 |

**재검증 필요 항목**: 이미지 업로드와 Quill 저장 경로, Qdrant 컬렉션을 사용하는 기능, Redis 의존 기능, 외부 API 및 배포용 설정은 로그인 성공만으로 전체 기능 검증이 완료된 것은 아니다.

## 2. 폴더 및 구성 개요

```text
C:\
├── JAVA\jdk-17\
├── workspace\miniPX\
│   ├── backend\server\         # Spring Boot / Maven Wrapper
│   └── frontend\               # Vue / Vite
├── mysql-backup\
│   ├── mpx_schema.sql
│   └── mpx_data.sql
└── qdrant\
    ├── storage\
    └── snapshots\
```

- MySQL: Windows 서비스 `MySQL80`, TCP `127.0.0.1:3306`.
- Redis: Docker `dev-redis`, `127.0.0.1:6379`.
- Qdrant: Docker `qdrant`, `127.0.0.1:6333`(HTTP), `127.0.0.1:6334`(gRPC).
- Spring Boot와 Vite: 새 PC에서 실행, Vite는 `http://localhost:5173/` 확인.

## 3. Git 및 Java 개발환경 이전

### 3.1 기본 도구 준비

1. Windows 11 새 PC에 Git 및 IntelliJ IDEA를 설치한다.
2. 프로젝트에 맞는 **JDK 17**을 준비한다. 이번 이전에서는 기존 PC의 JDK를 `C:\JAVA\jdk-17`로 복사했다.
3. `JAVA_HOME=C:\JAVA\jdk-17`을 사용자 또는 시스템 환경변수로 설정하고 `Path`에 `%JAVA_HOME%\bin`을 추가한다.
4. 필요하다면 Windows 컴퓨터 이름에 비ASCII 문자가 포함되지 않도록 점검한다. 이번 환경은 `SM-TAB`을 사용했다.

PowerShell 확인:

```powershell
java -version
javac -version
$env:JAVA_HOME
git --version
```

### 3.2 저장소 복제

```powershell
New-Item -ItemType Directory -Force -Path C:\workspace
cd C:\workspace
git clone https://github.com/yhoo0094/miniPX.git
cd .\miniPX
git status
```

이번 이전에서는 기본 브랜치 `main`을 사용했다. 로컬에만 존재하는 미커밋 변경·Git 무시 파일은 복제로 이전되지 않으므로 별도 확인한다.

### 3.3 백엔드 Maven 빌드

```powershell
cd C:\workspace\miniPX\backend\server
.\mvnw.cmd clean compile
```

정상 판정: `BUILD SUCCESS`. 프로젝트는 Maven Wrapper를 사용하므로 시스템 전역 Maven 설치에 의존하지 않아도 된다.

## 4. Node.js / VS Code / 프론트엔드

1. VS Code를 설치한다. 이번 이전에서는 `1.147.0`으로 확인했다.
2. NVM for Windows를 이용하여 Node.js `20.17.0`을 준비했다(당시 NVM `2.0.1`).
3. PowerShell에서 Node/npm 버전을 확인한다.

```powershell
nvm install 20.17.0
nvm use 20.17.0
node -v
npm -v
```

예상: `v20.17.0`, `10.8.2`.

```powershell
cd C:\workspace\miniPX\frontend
npm ci
npm run build
npm run dev
```

접속: `http://localhost:5173/`.

**주의**: `npm ci`에서 보안 취약점 22개(당시 high 16개 포함)와 Sass `@import` 사용 중단 경고가 나타났으나, 이전 과정에서는 의존성 버전을 임의 변경하지 않았다. 마이그레이션 완료 후 별도 점검 과제로 분리한다.

## 5. MySQL 8.0.36 설치 및 데이터 이전

### 5.1 새 PC MySQL 설치·초기화

이번에 사용한 MySQL 서버 버전은 `8.0.36`, 서비스 이름은 `MySQL80`이다. 새 PC에서는 초기 MySQL Installer가 PC의 한글 이름에서 생성된 로그 파일명과 관련된 문제로 정상 초기화되지 않았고, 이후 수동 초기화를 수행했다.

확인했던 구성 파일 경로:

```text
C:\ProgramData\MySQL\MySQL Server 8.0\my.ini
```

확인/수정했던 로그 설정값:

```ini
general_log_file="mysql-general.log"
slow_query_log_file="mysql-slow.log"
log-error="mysql.err"
log-bin="mysql-bin"
bind-address=127.0.0.1
```

**중요**: 아래 수동 초기화는 **새로운 빈 데이터 디렉터리에서만** 실시한다. 기존 MySQL 데이터가 있는 PC에서 실행하면 데이터 손실 위험이 있다. 설치 프로그램이 `my.ini`를 덮어쓸 수 있으므로 설정 파일 백업을 권장한다.

빈 데이터 디렉터리 확인 후 실행했던 명령:

```powershell
& "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqld.exe" `
  --defaults-file="C:\ProgramData\MySQL\MySQL Server 8.0\my.ini" `
  --initialize-insecure --console
```

`--initialize-insecure`는 임시로 비밀번호 없는 `root` 계정을 생성하므로 **즉시 비밀번호를 설정**해야 한다. 이번에는 초기화 이후 `MySQL80` 서비스를 시작하고 root 비밀번호를 설정했다. 수동 초기화 과정을 일반적인 기존 DB에 반복 적용하지 않는다.

서비스 확인:

```powershell
Get-Service MySQL80
```

MySQL 접속 확인:

```powershell
& "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe" -h 127.0.0.1 -u root -p
```

### 5.2 기존 PC: 백업 정책

- 대상 데이터베이스: `mpx`.
- **전체 스키마**: 26개 테이블 구조, 루틴, 트리거, 이벤트 포함.
- **데이터**: 24개 테이블만 이전.
- `tb_log_login`, `tb_log_req`: 테이블 **구조만 이전**, 데이터 제외.

기존 PC의 PowerShell에서 다음과 같이 실행한다. 백업 위치는 `C:\mysql-backup`이다. 비밀번호는 `-p` 프롬프트에서 입력한다.

```powershell
New-Item -ItemType Directory -Force -Path C:\mysql-backup

& "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqldump.exe" `
  -u root -p --no-data --routines --triggers --events `
  --set-gtid-purged=OFF --databases mpx `
  --result-file="C:\mysql-backup\mpx_schema.sql"

& "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqldump.exe" `
  -u root -p --single-transaction --quick --no-create-info `
  --skip-triggers --set-gtid-purged=OFF --no-create-db `
  --ignore-table=mpx.tb_log_login `
  --ignore-table=mpx.tb_log_req `
  --databases mpx `
  --result-file="C:\mysql-backup\mpx_data.sql"
```

백업 당시 확인한 파일:

| 파일 | 크기 | 용도 |
|---|---:|---|
| `mpx_schema.sql` | 35,968 bytes | DB·테이블 구조 등 |
| `mpx_data.sql` | 2,641,549 bytes | 로그 2개 제외 데이터 |

**참고**: 위 명령은 이전 당시 사용한 옵션에 맞춰 정리한 재실행 예시이다. MySQL 서버 버전·권한·루틴 특성에 따라 경고나 추가 옵션이 필요할 수 있다.

### 5.3 새 PC: 백업파일 복사 및 복원

USB 등을 이용해 두 SQL 파일을 새 PC의 `C:\mysql-backup`으로 복사하고 크기를 확인한다.

```powershell
Get-Item C:\mysql-backup\mpx_schema.sql, C:\mysql-backup\mpx_data.sql |
  Select-Object Name,Length
```

MySQL 클라이언트의 표준입력을 이용하여 **스키마 먼저, 데이터 다음** 순서로 복원한다. 아래 명령은 PowerShell에서 `cmd /c`를 통해 입력 리디렉션을 처리하는 예시다.

```powershell
cmd /c '"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe" -u root -p < "C:\mysql-backup\mpx_schema.sql"'
cmd /c '"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe" -u root -p < "C:\mysql-backup\mpx_data.sql"'
```

명령 실행 후 다음 쿼리로 검증한다.

```sql
USE mpx;
SHOW TABLES;
SELECT COUNT(*) FROM tb_log_login;
SELECT COUNT(*) FROM tb_log_req;
SELECT COUNT(*) FROM tb_user;
```

이번 이전의 최종 결과는 **26개 테이블 일치**, 기존 PC와 데이터 건수 대조 완료, 로그 2개 테이블은 0건이다. 검증 시 확인한 예시: `tb_user=26`, `tb_item=1586`, `tb_order=542`. 숫자는 이후 데이터 변경에 따라 달라질 수 있다.

## 6. Docker Desktop / WSL2 / Redis

### 6.1 Docker 환경

새 PC에 WSL2 및 Docker Desktop을 설치했다. 당시 확인한 버전은 WSL `3.0.5`, Docker Desktop `4.101.0`, Docker CLI `29.10.1`이며 **WSL2 기반 Linux 컨테이너 엔진**을 사용한다. 별도의 Ubuntu 배포판 설치는 필수 요구사항이 아니었다.

Docker Desktop 실행 후 확인:

```powershell
docker version
docker ps
```

### 6.2 Redis 설치 및 실행

기존 PC에는 `redis-local`(6380), `dev-redis`(6379), Redis UI 컨테이너 등이 존재했으나, 실제 백엔드 설정은 6379를 사용한다. 따라서 새 PC에는 `dev-redis`만 구성했다.

```powershell
docker pull redis:7
docker run -d --name dev-redis --restart unless-stopped `
  -p 127.0.0.1:6379:6379 redis:7

docker exec dev-redis redis-cli PING
```

정상 결과: `PONG`.

Spring Boot Redis 설정(프로젝트에서 확인됨):

```properties
spring.data.redis.host=${REDIS_HOST:localhost}
spring.data.redis.port=${REDIS_PORT:6379}
spring.data.redis.username=default
spring.data.redis.timeout=10s
```

따라서 새 PC에서 `REDIS_HOST`, `REDIS_PORT`를 별도로 설정하지 않아도 localhost:6379로 연결된다. 이 구성은 **개인 로컬 개발용**이며 Docker 포트를 127.0.0.1로 제한했다.

## 7. Qdrant 설치 및 실행

기존 PC `docker inspect` 결과:

- 이미지: `qdrant/qdrant:latest`
- HTTP 포트: `127.0.0.1:6333`
- gRPC 포트: `127.0.0.1:6334`
- 저장 경로: `C:\qdrant\storage` → `/qdrant/storage`
- 스냅샷: `C:\qdrant\snapshots` → `/qdrant/snapshots`
- 재시작 정책: `unless-stopped`

새 PC에서 실행한 절차:

```powershell
New-Item -ItemType Directory -Force -Path "C:\qdrant\storage"
New-Item -ItemType Directory -Force -Path "C:\qdrant\snapshots"

docker pull qdrant/qdrant:latest

docker run -d `
  --name qdrant `
  --restart unless-stopped `
  -p 127.0.0.1:6333:6333 `
  -p 127.0.0.1:6334:6334 `
  -v "C:\qdrant\storage:/qdrant/storage" `
  -v "C:\qdrant\snapshots:/qdrant/snapshots" `
  qdrant/qdrant:latest

docker ps
Invoke-RestMethod http://localhost:6333/collections
```

검증 결과: Qdrant 상태 `ok`, 빈 컬렉션 목록. 데이터는 이전하지 않았다. Dashboard: `http://localhost:6333/dashboard`.

Spring Boot 설정:

```properties
qdrant.base-url=http://${QDRANT_HOST:127.0.0.1}:${QDRANT_PORT:6333}
```

기본값이 로컬 Qdrant 주소와 일치하므로 별도 환경변수 설정이 필요하지 않았다.

## 8. Spring Boot 환경변수와 dev 프로파일

### 8.1 DB 환경변수

프로젝트의 실제 설정:

```properties
spring.datasource.driver-class-name=net.sf.log4jdbc.sql.jdbcapi.DriverSpy
spring.datasource.url=jdbc:log4jdbc:mysql://${MPX_DATABASE_URL}:3306/mpx?serverTimezone=Asia/Seoul
spring.datasource.username=${MPX_DATABASE_USERNAME}
spring.datasource.password=${MPX_DATABASE_PASSWORD}
```

이번 새 PC에서는 Windows **사용자 환경변수**에 다음을 등록했다.

| 이름 | 값 / 원칙 |
|---|---|
| `MPX_DATABASE_URL` | `127.0.0.1` |
| `MPX_DATABASE_USERNAME` | `root` (개인 로컬 이전 검증용) |
| `MPX_DATABASE_PASSWORD` | 새 PC MySQL root 비밀번호 (문서에 쓰지 않음) |
| `JWT_SECRET` | 기존 Eclipse 실행 설정의 JWT 비밀키 (문서에 쓰지 않음) |

Windows 환경변수 설정(한글 UI): **Win + R → `sysdm.cpl` → 고급 → 환경 변수 → 사용자 변수**.

변경 후 IntelliJ를 완전히 재시작한다. IntelliJ PowerShell에서 값 존재 여부만 검증:

```powershell
$env:MPX_DATABASE_URL
$env:MPX_DATABASE_USERNAME
[bool]$env:MPX_DATABASE_PASSWORD
[bool]$env:JWT_SECRET
```

검증 값: `127.0.0.1`, `root`, `True`, `True`.

**중요**: `root`로 애플리케이션을 실행하는 것은 이번 개인 로컬 환경에서만 임시 허용했다. 공용/운영 환경은 최소 권한 DB 계정을 사용한다.

### 8.2 JWT 설정의 출처

기존 PC Windows PowerShell에서는 `[bool]$env:JWT_SECRET`가 `False`였지만, **기존 Eclipse → 실행 → 실행 구성 → Spring Boot App → 해당 설정 → 환경(Environment) 탭**에 `JWT_SECRET`이 직접 등록되어 있었다. 따라서 Windows 전역 환경변수만 조사하면 누락될 수 있다. 키는 안전하게 이전하고 노출하지 않는다.

이전 중 확인한 코드:

```java
@Value("${jwt.secret}")
private String jwtSecret;
```

새 PC의 `JWT_SECRET` 등록 후 다음 실행 단계로 넘어갈 수 있었다.

### 8.3 Spring 프로파일

최초 실행에서 `quill.image-path` 설정값을 찾지 못했다. 해당 값은 `application-dev.properties`에 있으므로 `dev` 프로파일을 활성화했다.

```powershell
cd C:\workspace\miniPX\backend\server
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

이 명령으로 백엔드 서버 실행에 성공했다. 설정 파일에 저장된 `quill.image-path`가 가리키는 **실제 디렉터리 존재 및 쓰기 권한**은 이미지 업로드 기능 검증 시 별도 확인해야 한다.

## 9. IntelliJ IDEA 실행 구성(한글 UI 기준)

1. **실행 → 실행/디버그 구성 편집**으로 이동한다.
2. 왼쪽 상단 `+`에서 **Spring Boot**를 선택한다.
3. 다음 값을 지정한다.

| 항목 | 값 |
|---|---|
| 이름 | `miniPX - DEV` |
| 실행 위치 | 로컬 머신 |
| SDK | Java 17 |
| 메인 클래스 | `com.mpx.minipx.MinipxApplication` |
| 활성화된 프로파일 | `dev` |
| 작업 디렉터리 | `C:\workspace\miniPX\backend\server` |

4. **옵션 수정 → 작업 디렉터리**에서 숨겨진 항목을 표시할 수 있다(IDE 버전에 따라 위치가 달라질 수 있음).
5. **적용 → 확인** 후, 터미널에서 실행 중인 서버가 있다면 `Ctrl + C`로 종료한다.
6. IntelliJ의 ▶ **실행**으로 백엔드를 시작한다.

**실제 결과**: IntelliJ 실행 버튼으로 Spring Boot 실행 성공.

## 10. 최종 통합 실행 및 로그인 검증

1. Docker Desktop 엔진이 실행 중인지 확인한다.
2. `docker ps`에서 `dev-redis`와 `qdrant`가 `Up` 상태인지 확인한다.
3. `MySQL80` 서비스가 실행 중인지 확인한다.
4. IntelliJ에서 `miniPX - DEV` 실행 구성으로 Spring Boot 서버를 기동한다.
5. VS Code에서 `C:\workspace\miniPX\frontend`를 열고 터미널에서 다음 명령을 실행한다.

```powershell
cd C:\workspace\miniPX\frontend
npm run dev
```

6. 브라우저 `http://localhost:5173/` 접속 후 기존 계정으로 로그인한다.

**실제 최종 결과**: 프론트엔드 화면 표시 및 로그인 성공. 따라서 PC 이전의 핵심 구성이 정상 동작하는 것으로 검증됐다.

## 11. 실제 오류와 해결 이력

| 오류/현상 | 원인 | 적용한 해결 |
|---|---|---|
| MySQL Installer 초기화 실패 | 한글 PC 이름과 연관된 로그 파일명 문제 | 영문 PC 이름 사용, `my.ini` 파일명 ASCII 지정, 새 빈 DB에서 수동 초기화 |
| `admin` 계정 접속 시 ERROR 1045 | 새 PC MySQL에 `admin` 계정 없음 | 로컬 개발환경에서는 환경변수 사용자명을 `root`로 변경 |
| `Could not resolve placeholder 'jwt.secret'` | JWT 비밀키를 실행 환경에서 찾지 못함 | 기존 Eclipse Spring Boot App의 Environment 탭에서 `JWT_SECRET` 확인 후 이전 |
| `Could not resolve placeholder 'quill.image-path'` | `application-dev.properties`가 활성화되지 않음 | `dev` 프로파일로 실행 |
| Docker Qdrant 데이터 없음 | 기존 데이터 비이전 정책 | 새 빈 Qdrant 구성; API `ok` 검증 |
| Node/npm 보안·Sass 경고 | 구 의존성·Sass 문법 경고 | 이전 중 강제 수정하지 않고 추후 정비 과제로 분리 |

## 12. 재설치 전/후 체크리스트

### 기존 PC에서 확보

- [ ] Git 원격에 반영되지 않은 소스·설정·로컬 파일 확인
- [ ] JDK 버전 및 `JAVA_HOME` 확인
- [ ] Node.js/npm 버전 확인
- [ ] Eclipse 실행 구성의 **환경변수** 확인 (`JWT_SECRET` 등)
- [ ] MySQL 스키마·데이터 백업 및 파일 크기 확인
- [ ] Redis/Qdrant Docker 이름, 포트, 볼륨, 재시작 정책 확인
- [ ] 프로젝트 설정 파일의 경로·활성 프로파일 확인

### 새 PC에서 검증

- [x] Git clone 및 Maven 컴파일 성공
- [x] Node/npm 버전 확인, `npm ci` 및 Vite 빌드 성공
- [x] MySQL `mpx` 26개 테이블 및 건수 검증
- [x] 두 로그 테이블 데이터 제외 확인
- [x] Redis `PONG`
- [x] Qdrant `status=ok`
- [x] 필수 환경변수 등록
- [x] IntelliJ Spring Boot `dev` 프로파일 기동
- [x] Vue 화면 표시·로그인 성공
- [ ] 이미지 업로드/Quill 파일 경로 기능 테스트
- [ ] Qdrant 실제 검색/컬렉션 생성 기능 테스트
- [ ] Redis를 사용하는 세션·캐시 등 기능별 테스트
- [ ] 외부 API 키/서비스 및 파일 업로드 데이터 이전 필요 여부 확인
- [ ] 보안 취약점 및 의존성 정리 별도 수행

## 13. 자주 쓰는 점검 명령어 모음

```powershell
# 버전/기본 구성
java -version
node -v
npm -v
git --version

# MySQL 서비스
Get-Service MySQL80

# Docker / Redis / Qdrant
docker ps
docker exec dev-redis redis-cli PING
Invoke-RestMethod http://localhost:6333/collections

# 필수 환경변수 (비밀번호 값 자체는 출력하지 않음)
$env:MPX_DATABASE_URL
$env:MPX_DATABASE_USERNAME
[bool]$env:MPX_DATABASE_PASSWORD
[bool]$env:JWT_SECRET

# 백엔드 (IntelliJ 대체 실행)
cd C:\workspace\miniPX\backend\server
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"

# 프론트엔드
cd C:\workspace\miniPX\frontend
npm run dev
```

---

**작성 메모**: 이 문서는 실제 대화에서 실행 성공이 확인된 내용과, 그 절차를 재현하기 위한 명령어를 함께 정리했다. 재실행 예시 중 환경마다 차이가 있을 수 있는 설치·복원 명령은 실행 전 데이터 디렉터리와 기존 백업을 반드시 확인한다.
