# Spotly

서울·수원 문화행사를 날짜와 위치로 탐색하는 웹 서비스입니다. 방문자는 행사를 저장하고, 직접 접수를 지원하는 회차를 예약하거나 취소할 수 있습니다. 운영자는 행사장 좌표를 검수하고 공개 위치를 관리합니다.

이 저장소는 구현과 검증 방법을 살펴볼 수 있도록 선별한 **포트폴리오용 소스 사본**입니다. 실행에 운영 계정이나 클라우드 연결이 필요하지 않습니다. 기본 실행 예제에는 테스트 행사만 들어 있습니다.

## 코드에서 볼 수 있는 세 가지 문제

| 상황 | 설계와 확인할 코드 |
|---|---|
| 마지막 한 자리에 여러 신청이 몰리고 확정 응답도 유실될 수 있습니다. | [예약 함수](backend/src/main/resources/db/event/V17__reserve_visitor_seat.sql)는 신청 번호와 회차 잠금으로 재시도와 정원을 다룹니다. [검사](tools/verification/PrRiskProbe.java)에서 서로 다른 두 회원의 동시 신청과 재요청 뒤 남은 유효 예약을 확인합니다. |
| 원자료의 좌표가 변경되면 검수하지 않은 위치가 검색에 섞일 수 있습니다. | [공개 좌표 이력](backend/src/main/resources/db/event/V12__publish_coordinate_releases.sql)과 [위치 검색](backend/src/main/java/kr/spotly/event/repository/EventSearchRepository.java)을 분리해 공개 대상과 PostGIS 반경 조건을 적용합니다. |
| 작업 승인과 철회 알림이 순서대로 오지 않을 수 있습니다. | [승인 처리](backend/src/main/java/kr/spotly/workflow/service/ApprovalService.java)와 [작업 상태](backend/src/main/java/kr/spotly/workflow/entity/WorkflowJob.java)에서 승인 버전, 담당자와 시도 번호를 확인합니다. 철회 뒤 과거 알림이 다시 오는 조건을 검사할 수 있습니다. |

Spring Boot 한 앱에서 PostgreSQL·PostGIS는 행사·회원·예약을, MySQL은 작업 이력을 담당합니다. Redis는 최근 조회와 접속 상태 등에 사용합니다. [React 화면](frontend/src/Explore.jsx)은 Vite의 개발 프록시를 통해 Spring API를 호출합니다.

## 빌드와 격리 검사

JDK 21, Node.js 22, npm, Docker와 Compose v2가 필요합니다. Gradle은 동봉한 래퍼를 사용합니다. 첫 실행에는 패키지·이미지 다운로드가 필요할 수 있습니다. 아래 명령은 저장소 루트에서 실행합니다.

```sh
(cd frontend && npm ci && npm run build)
(cd backend && ./gradlew --no-daemon -I ../tools/verification/pr_risk.gradle \
  -PriskSources=../tools/verification -PriskReport=build/pr-check bootJar prRiskProbe)
```

검사는 Testcontainers로 임시 MySQL과 PostGIS를 띄워 승인 철회와 마지막 좌석 경쟁을 확인합니다. 결과는 `backend/build/pr-check`에 남습니다. 개발용 DB를 먼저 실행할 필요는 없습니다.

## 테스트 행사로 둘러보기

macOS 또는 Linux에서 아래 블록을 **첫 번째 터미널**에서 실행합니다. 빈 전용 DB에 한해 2026년 11월 23일을 기준으로 테스트 일정을 만듭니다. 비밀번호와 서명 키는 실행할 때 생성되어 이 터미널에서만 사용합니다. 다른 DB나 계정 설정은 사용하지 마세요.

```sh
cd backend
export PORTFOLIO_MYSQL_ROOT_PASSWORD="$(openssl rand -hex 32)"
export SPOTLY_DB_PASSWORD="$(openssl rand -hex 32)"
export SPOTLY_EVENT_DB_PASSWORD="$(openssl rand -hex 32)"
export SPOTLY_AUTH_JWT_KEY="$(openssl rand -base64 32)"
export SPOTLY_DB_USERNAME=spotly SPOTLY_EVENT_DB_USERNAME=spotly
export SPOTLY_DB_URL='jdbc:mysql://127.0.0.1:23306/spotly_fixture?sslMode=DISABLED&allowPublicKeyRetrieval=true'
export SPOTLY_EVENT_DB_URL='jdbc:postgresql://127.0.0.1:35432/spotly_fixture'
export SPRING_DATA_REDIS_HOST=127.0.0.1 SPRING_DATA_REDIS_PORT=26379 SPRING_PROFILES_ACTIVE=fixture,visitor-auth
export SERVER_ADDRESS=127.0.0.1 SERVER_PORT=28080
docker compose -f compose.local.yaml up -d --wait && ./gradlew --no-daemon bootRun
```

**두 번째 터미널**에서 아래 명령을 실행한 뒤 [예시 날짜의 일정](http://127.0.0.1:25173/schedule?date=2026-11-23)을 엽니다. 첫 빌드에서 npm 의존성을 설치한 상태를 전제로 합니다.

```sh
cd frontend
SPOTLY_API_TARGET=http://127.0.0.1:28080 npm run dev -- --host 127.0.0.1 --port 25173 --strictPort
```

테스트 행사에는 실제 예매 회차·공식 포스터가 없습니다. 예약 경쟁은 위의 격리 검사에서 확인합니다. 지도 탭을 열면 OpenStreetMap 타일 서버에 요청할 수 있습니다. 행사 원문과 외부 이미지 데이터는 동봉하지 않습니다.

각 터미널에서 Ctrl+C로 종료합니다. 첫 번째 터미널에서 아래 명령으로 이 예시의 전용 컨테이너와 임시 데이터를 정리합니다. 새 비밀번호로 다시 시작하기 전에 이전 예시 볼륨까지 정리하세요.

```sh
docker compose -f compose.local.yaml down -v
unset PORTFOLIO_MYSQL_ROOT_PASSWORD SPOTLY_DB_PASSWORD SPOTLY_EVENT_DB_PASSWORD SPOTLY_AUTH_JWT_KEY
```

## 범위

운영용 게시·배포 자동화, 실제 계정과 인증 정보, 개발 기기 설정, 원본 행사 데이터·사진, 이슈와 검토 이력, 전체 내부 검사 모음은 제외했습니다. 실제 수집과 외부 연동은 실행 예제에 포함하지 않습니다. 로컬 시험으로 실제 사용자 수나 서비스의 처리량을 추정하지 않습니다.
