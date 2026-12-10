# API-01~08 입금·출금·Fink 내부 이체

## B안에서의 서버와 데이터 소유권

서비스 VPC(`10.0.0.0/16`)의 서버1이 고객 JWT를 검증하고 DB1(서비스·시황)에 접속한다. OCR·FDS 서버3과 시황 서버4에는 DB 접속 정보를 주지 않는다. 서버1은 Peering을 통해 원장 VPC(`10.1.0.0/16`)의 서버2 내부 API를 호출한다. 서버2만 DB2(금융 원장)에 접속한다. 원장 VPC에는 인터넷 게이트웨이가 없고 서버2에는 공인 IP가 없다. 이 구조는 팀의 배포 기준이며 아래 테스트는 루프백에서 수행한다.

11월 테이블 정의서 두 판본에는 예전 DB 번호와 서비스 쪽 계좌 사본이 나온다. 현재 팀 인수인계 문서와 B안의 논리 번호를 사용한다. 서버1의 기존 로컬 PostgreSQL 이름 `db2`는 그대로 쓰며, 서버2의 로컬 기본값은 H2다. 일반 원장 검증에는 서버2 전용 PostgreSQL DataSource와 DDL 자동 변경을 끈 실행 설정이 필요하다.

## 실행 범위

로컬 실행기는 고객 JWT를 검증하는 서버1, 서비스 호출을 인증하는 서버2, PostgreSQL DB 두 개를 함께 실행한다. 서버1은 DB1에만 접속하고 서버2는 DB2에만 접속한다. 서버1의 HTTP 호출·요청 저장 코드와 서버2의 거래 계산·원장 저장 코드는 각 서버의 `src/main`에 있다. 로컬 서비스 인증과 승인 데이터는 `src/test`에 있다. 연동을 설정하지 않은 일반 JAR에서 서버1 POST는 유효한 요청에 `503 CORE_NOT_CONNECTED`를 반환한다.

| 작업 | 로컬에서의 동작 | 운영 전 필요한 합의 |
| --- | --- | --- |
| 입금 | 승인 참조의 회원·계좌·금액이 모두 일치할 때 1회만 원장 반영 | 승인 원본의 신뢰성·취소·소비 시점 |
| 출금·이체 | 미해제 동결이 있는 출금 계좌에서 돈이 나가는 경로 차단. 테스트 정책상 수신만 하는 계좌의 동결은 수신을 막지 않는다 | 동결 적용 범위, 개설 잔액, 계좌 내 거래 순서 |
| 멱등성 | DB2 요청 연결과 양쪽 거래가 한 트랜잭션에서 커밋된다 | 연결 테이블, 외래키·UNIQUE·권한, 다른 원장 작성자의 동시성 방식 |
| DB1 | 접수와 결과를 분리해 저장. 이체의 출금쪽 거래번호를 `result_tx_no`에 기록 | DB1 최종 스키마, 상태 UPDATE·번호 의미·보존 기간, 요청 원본 보관 |
| 서비스 인증 | 루프백에서 서버 전용 임시 자격 증명으로 HTTP Basic 인증 후 회원 컨텍스트 사용 | 운영 서비스 신원, 암호화된 전송, 자격 증명 보관·교체, 공통 인증 담당자 검토 |

## API-08 일반 Spring 실행 설정

아래 활성화 옵션은 기본적으로 꺼져 있으며, 각 서버의 실행 시 환경 설정으로 켠다. 이 PC의 기본 DDL 모드는 서버1 `update`, 서버2 H2 `create-drop`이다. 이번 두 일반 JAR 검증은 각각 `spring.jpa.hibernate.ddl-auto=none`, `spring.sql.init.mode=never`로 실행했다. 공통 `application.properties`와 DB 초기화 스크립트는 그대로 사용한다.

| 서버 | 설정 | 동작 |
| --- | --- | --- |
| 서버1 | `fink.ledger.client.enabled=true` | 서버2 내부 API를 호출하는 `LedgerClient`를 등록한다. 잔액·내역의 회원–계좌 관계는 서버2가 DB2에서 검증한다. |
| 서버1 | 거래 쓰기 Bean | 일반 구성은 조회용 `LedgerClient`만 등록한다. 실제 거래 활성화 전에는 DB1 `account`·`ledger` 사본 INSERT/SELECT와 `transfer`·`transfer_intent`의 제한된 요청 기록 권한 및 운영 계약을 확인해야 한다. |
| 서버1 | `fink.ledger.client.base-url`, `fink.ledger.client.service-secret` | 서버2 기본 주소와 별도 서비스 인증 정보를 외부에서 받는다. 원격 주소는 HTTPS를 사용하며 평문 HTTP는 `127.0.0.1`에 한해 허용한다. 서비스 인증 방식은 기존 로컬 HTTP Basic 계약이므로 실제 배포 전 팀 합의가 필요하다. |
| 서버2 | `fink.ledger.store.enabled=true` | 기존 JDBC 요청 저장소를 등록한다. DB2에 승인된 `ledger_request_link`와 전용 계정 권한이 필요하다. |

DB1의 `transfer`는 회원 번호 없이 `account_id`를 저장한다. 현재 DB1의 요청 단건·목록은 읽을 수 있는 `account(account_id, member_id)` 소유 관계가 필요하다. 누락 시 HTTP 503(`TRANSFER_STORE_NOT_READY`)을 반환한다. 잔액·원장내역은 이 사본이나 요청 저장 옵션 없이도 서버2에 전달된다. 요청 저장 옵션을 끄면 POST는 DB1에 접수하지 않는다. 영구적인 요청 소유자 매핑 또는 서버2의 최소 소유권 확인 API는 팀 계약 후 적용한다. 이전 요청을 새 테이블에 임의로 소급 연결하지 않는다.

서버1→서버2 호출에는 일반 고객 JWT를 전달하지 않는다. 서버2 인증 담당자가 `/internal/ledger/**`에서 서비스 신원과 회원 컨텍스트를 검증하고 그 결과를 `LedgerCallerVerifier`로 제공해야 한다. `X-Fink-Member` 헤더는 인증된 서버1이 전달한 경우에만 신뢰한다. 기존 보안 필터나 `LedgerDepositVerifier`는 자동으로 등록되지 않는다. 입금 승인 어댑터는 승인 원본에서 참조번호, 회원, 계좌, 금액, 유효·소비 상태를 확인해야 한다.

`ledger_request_link`는 요청번호, 입금 승인 참조, 원장 거래번호의 유일성과 이체 양쪽 번호의 연결을 보장한다. 원장 INSERT와 같은 트랜잭션으로 처리하며 `ledger`에는 `UPDATE`·`DELETE` 권한이 필요 없다. DB1의 `transfer_intent`는 원 회원, 승인 참조, 전송 단계, FDS 실패 사유와 확정 거절을 보관한다. 현재 쓰기 코드의 상태 변경은 `transfer(status, result_tx_no, processed_at)`와 `transfer_intent(dispatch_stage, fds_failure, rejection)`에 한정된다. `attempts = 1`은 최초 전송 권한 획득과 확정 거절의 보호 조건으로 유지하며 조회 복구 중 증가하지 않는다.

운영 적용 제안은 DB1 `transfer_intent`에 NULL 허용 `dispatch_stage varchar(20)`와 `fds_failure varchar(40)`를 추가하고, 앱 계정의 읽기·접수 INSERT 및 위 컬럼 UPDATE 권한을 확인하는 것이다. 기존 행의 단계는 NULL로 유지하고 새 접수만 코드에서 명시적으로 `NOT_SENT`로 저장한다. 현재 컬럼·제약 변경은 격리 픽스처에만 있다. 운영 마이그레이션, 요청 저장소와 FDS 승인 계약은 팀 합의가 필요하다.

## Windows 로컬 실행

저장소 루트에서 Java 17 JDK, Python 3.9 이상, PostgreSQL 서버 도구와 Gradle Wrapper를 사용한다. 처음에 기존 Gradle 의존성을 받아야 하면 네트워크가 필요하다. 이 PC에서는 Java 클래스패스에 한글 경로가 들어가지 않도록 두 모듈의 소스를 영문 임시 경로에 복사해 검증했다. 아래 예시는 그 사본의 루트에서 실행한다.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot'
$env:PG_BIN = 'C:\Program Files\PostgreSQL\19\bin'
py -3.12 -u internal-server/src/test/ledger-local/run.py
```

실행기는 새 임시 디렉터리에서 `initdb`를 실행하고 임의의 루프백 포트에 PostgreSQL을 띄운다. 실제 데이터 경로가 이번에 만든 디렉터리인지 검사한 뒤 `fink_api0201_test`, `fink_transfer_test`와 전용 계정을 만든다. 역할별 비밀번호와 고객 JWT 키는 실행할 때 생성한다. 두 서버의 Gradle 테스트를 실행하고 각 테스트 클래스패스로 Spring을 기동한다. 서버에서는 `ddl-auto=none`, SQL 자동 초기화 비활성화를 사용한다. JUnit은 픽스처를 재생성하기 직전에 이번 실행의 UUID와 DB의 마커도 대조한다. 테스트가 끝나면 서버, 임시 DB, 임시 파일을 정리한다. 팀 `init.sql`은 실행하지 않는다. JUnit의 `ledger-test-schema.sql`은 픽스처를 다시 만들므로 이 실행기에서 만든 폐기용 DB에서만 사용한다.

DB2 앱 계정에는 원장 SELECT·INSERT와 필요한 시퀀스 권한만 부여한다. DB1 앱 계정은 요청을 추가하고 상태·거래번호 및 테스트 요청 메타데이터의 지정 컬럼만 갱신할 수 있다. 테스트에서 SMS를 발송하거나 AWS에 접속하는 단계는 없다.

### Postman

```powershell
py -3.12 -u internal-server/src/test/ledger-local/run.py --postman
```

같은 검증이 끝나면 터미널에 서버1의 **실제 포트**가 표시된다. Postman 환경 변수 `base`에 표시된 주소의 `http://127.0.0.1:포트` 부분을 넣는다. Authorization에서 **Bearer Token**을 골라 클립보드의 테스트 회원 7 토큰을 붙여 넣는다. 토큰은 30분간 유효하다. 실험이 끝나면 터미널에서 Enter를 누른다.

**입금** — `POST {{base}}/api/customer/transfers`, Body → raw → JSON

```json
{"requestNo":"PM-D-1","accountId":1,"requestType":"입금","amount":300,"depositReference":"APPROVAL-POSTMAN"}
```

**출금** — 같은 POST 주소

```json
{"requestNo":"PM-W-1","accountId":1,"requestType":"출금","amount":100}
```

**내부 이체** — 같은 POST 주소

```json
{"requestNo":"PM-T-1","accountId":1,"requestType":"이체","amount":200,"toAccountNo":"110-2000"}
```

각 POST는 200 응답의 `requestNo`, `status`, `resultTxNo`, `createdAt`, `processedAt`을 확인한다. 첫 입금 예제의 승인 원본은 한 번만 사용할 수 있다. **재시도할 때는 원 요청번호와 본문을 그대로 사용한다.** 승인 참조·계좌·금액을 바꿔 같은 번호를 쓰면 거절된다.

| 조회 목적 | GET 경로 | 확인할 값 |
| --- | --- | --- |
| DB1 단건 | `/api/customer/transfers/PM-T-1` | 요청 상태, 보내는 쪽 거래번호 |
| DB1 요청 목록 | `/api/customer/transfers?accountId=1&page=0&size=20` | 본인 계좌의 요청 이력 |
| DB2 현재 잔액 | `/api/customer/transfers/accounts/1/balance` | 마지막 원장의 `balanceAfter` |
| DB2 거래 내역 | `/api/customer/transfers/accounts/1/entries?size=2` | `entryId` 내림차순. 다음 페이지는 마지막 ID를 `beforeEntryId`로 전달 |

## 거래가 저장되는 순서

1. 서버1의 기존 JWT 필터가 고객 권한과 서명을 확인한다. `TransferController.getMemberId`가 인증 결과의 회원 ID를 양수로 읽는다.
2. `TransferService.create`와 `TransferEntity.validateRequest`가 요청번호, 거래 유형, 금액, 수신 계좌, 입금 승인 참조를 검사한다. `TransferJournal.reserve`가 DB1 계좌 소유권을 확인하고 요청과 원본 식별 정보를 한 번에 커밋한다. 중복 요청에는 회원·계좌·금액·유형·수신번호·승인 참조를 대조한다.
3. `NOT_SENT` 요청은 FDS를 검사한다. 승인된 경우 서버1이 조건부 UPDATE로 `POSSIBLY_SENT`를 독립 트랜잭션에 커밋한다. 이 전이를 커밋한 호출만 `LedgerClient.post`로 요청을 보낸다. 서버2의 `LedgerCallerVerifier`는 인증된 서버1이 전달한 회원 번호를 확인한다.
4. `LedgerService.create`가 DB2에서 계좌 소유권을 다시 확인하고 이미 처리된 요청인지 검사한다. 입금은 승인된 금액을 더한다. 출금은 잔액에서 금액을 뺀다. 이체는 보내는 계좌에서 빼고 받는 계좌에 더한다. 저장 금액은 세 경우 모두 **양수**다.
5. `LedgerRepository.insert`가 새 원장 행을 추가한다. 이체는 서로의 계좌번호를 가진 두 행을 추가한다. `JdbcLedgerRequestStore.insert`가 요청번호·거래번호·승인 참조·이체 양쪽 번호를 기록한다. 실패하면 같은 DB2 트랜잭션에서 모두 롤백된다.
6. 서버1은 서버2 쓰기 응답을 받은 뒤 mTLS `GET /internal/ledger/accounts/{accountId}/requests/{requestNo}/posting`으로 커밋된 원장을 읽는다. 원래 요청번호·회원·계좌·유형·금액·수신 계좌·승인 참조를 대조한다. 이체는 송신과 수신 원장을 함께 읽고 고객에게는 기존 완료 응답만 반환한다.
7. `TransferJournal.complete`는 DB1 한 트랜잭션에서 계좌 사본, 원장 사본, `transfer` 완료를 순서대로 반영한다. `result_tx_no`는 먼저 저장된 사본을 참조한다. 동일한 사본은 재사용하고 원본과 다른 사본은 유지한 채 `503 LEDGER_COPY_MISMATCH`로 보류한다.

### 보이는 금액과 실제 컬럼

`LedgerEntry`는 `entry_id, tx_no, account_id, entry_type, amount, balance_after, counterparty_account_no, memo, created_at`에 매핑된다. 출금 100원의 DB 행에는 `amount=100`, 기존 원장 응답에는 `amount=-100`이 들어간다. 잔액은 `balanceAfter`로 읽는다. `occurredAt`은 `created_at`에서 읽고, 내부 응답의 기존 `channel`은 원본 컬럼이 없어 null이다. `memo`는 기존 기록을 읽을 수 있고 새 요청에서는 비워 둔다. 임의로 승인 채널을 메모에 저장하지 않는다.

동결은 같은 계좌에서 정확한 `releases_id`를 가리키는 해제가 있어야 풀린다. 해제 ID는 동결 ID보다 커야 하고 해제 시각은 동결 시각 이상이어야 한다. 동결 두 건 중 하나만 해제하면 나머지는 유효하다. 상대 계좌번호는 거래 시점의 값을 링크에 보관해 재전송을 검증한다.

### 결과 유실과 거절

고객 상태 `처리중`에는 내부적으로 두 경로가 있다.

- `NOT_SENT`는 원장 요청이 전송되지 않았다는 뜻이다. FDS 보류·장애 코드만 기록하고 단계는 유지한다. 같은 요청번호와 본문으로 다시 호출하면 FDS부터 다시 검사한다.
- `POSSIBLY_SENT` 및 단계가 NULL인 기존 요청은 DB2 확정 결과 조회와 DB1 사본 반영만 시도한다. DB2 응답 유실, DB1 INSERT·UPDATE·커밋 실패 뒤에도 같은 경로로 복구한다. 조회할 결과가 없거나 조회가 실패하면 `503 RESULT_UNCONFIRMED`를 반환하고 처리중을 유지한다.

전송 단계 커밋 직후 HTTP 요청 전 서버가 중단되거나 커밋 결과 확인이 유실되면, 실제로 요청이 전송되지 않아도 DB1에 `POSSIBLY_SENT`가 남을 수 있다. DB2에서 확정 링크를 찾을 수 없다는 사실만으로 재전송하거나 거절하지 않는다. 확정 링크가 없는 미결 거래의 판정은 DB2의 영속 실패 기록과 대사 정책으로 별도 설계한다. 격리 실행기의 `--dispatch`는 JVM 중단과 전송 단계 커밋 실패를, `--copy`는 사본 INSERT 실패와 복구를 검증한다.

DB1의 `transfer.processed_at`은 DB1이 완료 또는 거절을 확정한 시각이다. 처리중에는 NULL이고, 재전송이 이미 확정된 시각을 변경하지 않는다. DB2의 `occurredAt`은 원장 행의 발생 시각이다. 이전 로컬 스키마를 사용하는 경우 최신 DB1 컬럼과 권한을 먼저 준비해야 한다. 테스트 후보 테이블 `transfer_intent`에 원 회원, 승인 참조, 전송 횟수와 확인된 거절 사유를 보관한다. `처리중`은 서버1에 접수 기록이 있다는 의미다. 첫 단독 전송에서 서버2가 알려준 잔액 부족·동결·입금 미승인 등은 `거절`로 기록하며, 같은 요청에는 같은 오류를 반환한다. DB 충돌·통신 장애·알 수 없는 응답은 `503 RESULT_UNCONFIRMED`로 반환한다. 동시 전송이나 앞선 응답 유실 때문에 하나의 거절로 최종 상태를 증명할 수 없으면 `처리중`으로 남긴다. 요청 하나의 **최종 거절까지 DB2에서 영속화하는 운영 계약**이나 미결 건 대사 절차는 팀과 정해야 한다. 자동 무한 재시도는 하지 않는다.

서버2의 내부 API는 `POST /internal/ledger/transfers`, `GET /internal/ledger/accounts/{id}/balance`, `GET /internal/ledger/accounts/{id}/entries`, `GET /internal/ledger/accounts/{id}/requests/{requestNo}`다. 마지막 GET은 원 요청의 송신 거래번호 및 이체의 `recipientTxNo`를 반환한다. 서버1의 일반 단건 GET은 DB1에 반영된 상태를 조회한다.

## 일반 실행과 회귀 검증의 결과 (2026-12-03)

- 일반 `InternalApplication`과 `ExternalApplication`을 별도 JAR로 실행했다. 고유한 루프백 포트와 권한이 분리된 임시 PostgreSQL을 사용했다. 양쪽 앱 계정 모두 상대 DB의 CONNECT 권한이 없었다.
- 격리 DB1에 후보 계약을 제공하고 요청 기록을 켰을 때 고객 입금·출금·이체는 모두 서버2 POST에 도달했다. 서버2 보안 단계에서 세 요청 모두 401, 서버1은 503을 반환했다. DB1에는 처리중 3건, DB2에는 추가 원장 0건·요청 연결 0건이었다. 일반 실행용 인증·승인 계약이 필요하다.
- 계좌 사본과 후보 테이블이 모두 없는 별도의 DB1에서도 잔액·내역 GET은 서버2까지 도달했다. 서버2의 검증기 미등록으로 503이었다. DB1 요청 조회와 쓰기는 저장소 미준비로 503이었다.
- 테스트 전용 환경에서는 승인 입금·출금·양방향 이체, 중복 재전송, 응답 유실, 동결·잔액 부족, 부분 실패의 롤백을 별도 검증한다. 로컬 결과로 AWS Peering, TLS 또는 팀 운영 DB 권한을 판정하지 않는다.

## 공부할 순서

| 순서 | 파일과 메서드 | 읽으며 확인할 내용 |
| --- | --- | --- |
| 1. Controller | `TransferController.create/read/balance/history`, `LedgerController.create` | URL과 JSON이 어떤 Java 인자로 들어가는지, 인증된 회원이 어디에서 오는지 추적한다. |
| 2. DTO | `TransferCreateRequest`, `TransferCreateResponse`, `LedgerEntryResponse`, `LedgerResult` | 요청 DTO와 응답 DTO의 필드를 비교한다. 금액을 표시할 때 부호를 바꾸는 위치를 찾는다. |
| 3. Entity | `TransferEntity.validateRequest`, `LedgerEntry`의 생성자 | 요청 금액의 범위와 DB 원장 행의 컬럼을 대응시킨다. |
| 4. Repository | `TransferRepository.findOwnedRequest`, `LedgerRepository.findHistory/hasUnreleasedFreeze/insert` | 소유 조건과 조회 순서를 SQL에서 찾고, 원장 저장 경로가 INSERT 하나인지 확인한다. |
| 5. Service | `TransferService.create`, `TransferExecution.submit`, `LedgerService.create/createPairedTransfer` | 잔액 1,000원에서 200원을 보내는 예를 따라 두 잔액과 원장 행을 종이에 써 본다. |
| 6. HTTP Client | `LedgerClient.post/balance/history` | 한 서버의 DTO가 HTTP 본문이 되고 결과가 DTO로 돌아온다. 읽기 제한시간과 결과 검사를 확인한다. |
| 7. 인증·권한 | 서버1 기존 `SecurityConfig`, `LocalLedgerServer.serviceAccount/verifiedMember`, `LedgerService.requireOwnedAccount` | 고객 인증, 서비스 인증, DB2 계좌 소유 확인은 각각 별도 단계다. |
| 8. 트랜잭션 | `TransferJournal.reserve/complete`, `LedgerService.create` | DB1 접수 커밋, DB2 원장 커밋, DB1 결과 커밋의 순서를 그려 본다. HTTP가 끊겨도 앞선 커밋은 남는다. |
| 9. 중복 방지 | `JdbcLedgerRequestStore.findByRequestNo/insert`, `LedgerService.linkedResponse` | 같은 요청이 어느 조건에서 기존 두 거래번호를 돌려주는지 확인한다. |
| 10. 통합 테스트 | `LedgerPostgresTest`, `ledger-local/run.py`의 `exercise` | 같은 잔액을 동시에 쓰거나 이미 커밋된 응답을 끊어도 원장 행 수와 잔액이 어떻게 유지되는지 확인한다. |

### 수업 기술과 추가로 필요한 기술

실제 수업 원본의 `src/main/java/example/Practice/practice3/MovieController.java`, `MovieService.java`, `MovieRepository.java`, `MovieDto.java`에서 GET·POST, 계층 분리, 일반 DTO와 Lombok, JpaRepository, @Transactional을 확인했다. `src/main/java/example/day07/TodoRepository.java`에서 직접 SQL을 작성하는 `@Query(nativeQuery = true)`를 확인했다. [수업 저장소](https://github.com/hyeon9654/springweb)

Java 수업의 `src/day19/Practice6.java`에서도 for와 if, 문자열 equals 비교를 확인했다. HTTP Client 수업 원본은 확인되지 않아 RestClient를 이번 연동에 추가된 기술로 분류했다. [Java 수업 예제](https://github.com/hyeon9654/2026_BACKEND/blob/HEAD/src/day19/Practice6.java)

| 기술 | 적용 지점 | CRUD 예제에 더해 필요한 이유 |
| --- | --- | --- |
| BigDecimal | 두 서비스의 금액 검사와 덧셈·뺄셈 | 원 단위 18자리의 정수를 정확하게 보존한다. |
| EntityManager.persist | LedgerRepository.insert | JpaRepository의 일반 save는 기존 키에 대해 merge할 수 있다. 원장은 새 행만 기록하는 기존 API를 유지한다. |
| SERIALIZABLE | LedgerService.create | 두 요청이 같은 마지막 잔액을 읽고 동시에 소비하면 하나가 취소된다. 재시도 때 새 트랜잭션에서 다시 읽는다. |
| JDBC·UNIQUE·ON CONFLICT | TransferJournal.reserve, JdbcLedgerRequestStore.insert | if로 먼저 중복을 조회해도 두 요청이 동시에 통과할 수 있다. DB 제약과 트랜잭션이 마지막 중복을 막는다. |
| RestClient·시간 제한 | LedgerClient | 일반 Java 메서드와 달리 다른 프로세스가 커밋한 뒤 반환값이 유실될 수 있다. 요청번호가 복구 기준이다. |
| 서비스 전용 자격 증명 | 로컬 두 서버의 테스트 구성 | 고객 JWT 하나만으로 서버2가 내부 호출까지 허용하면 안 된다. 테스트 자격 증명은 매 실행마다 별도로 발급한다. |

거래 계산은 수업과 같은 일반 클래스, 조건문, 반복문 구조를 유지한다. 난도가 높아지는 부분은 두 DB의 서로 다른 커밋 시점, 중복 실행 경쟁, 실제 통신 실패다. Python 실행기는 테스트 인프라에서만 사용한다.

## 고객 거래내역 및 상세 조회

고객 JWT를 `Authorization: Bearer <JWT>`로 보낸다. Flutter `Account.id`를 URL의 `accountId`로 사용하고, `Account.no`는 화면에 표시한다. 앱의 `AccountApi.readDeals` 실제 호출 및 JSON 변환은 프론트 담당자가 연결한다.

| 화면 | 호출과 필드 |
|---|---|
| M19 홈·M20 계좌 상세 | `GET /api/customer/transfers/accounts/{accountId}/history`, 최근 4건은 `page=0&size=4`. 현재 잔액은 기존 `/balance` |
| M21 거래내역 | 같은 `/history`. `type`은 `전체`(기본), `입금`, `출금`, `이체입금`, `이체출금`. `page` 기본 0, `size` 기본 5, 범위 1~100. 응답은 JSON 배열 |
| M22 거래 상세 | 완료 건의 `txNo`로 `GET /api/customer/transfers/accounts/{accountId}/history/entries/{txNo}`. 응답은 목록과 같은 형식의 객체 한 개 |
| 처리중·거절 요청 | 요청번호 확인이 필요하면 기존 `GET /api/customer/transfers/{requestNo}` 사용 |

```json
{
  "entryId": 104, "requestId": 1, "accountNo": "111-001",
  "type": "이체출금", "name": "이체출금", "otherNo": "222-002",
  "fromAccountNo": "111-001", "toAccountNo": "222-002",
  "amount": -50, "after": 90, "status": "완료",
  "txNo": "TX-OUT", "requestNo": "RQ-POSTED",
  "at": "2026-12-09T10:04:00", "processedAt": "2026-12-09T10:04:01", "reason": null
}
```

- M21의 `Deal`에는 같은 이름의 필드를 매핑하고 `at`은 `DateTime.parse`로 읽는다. 문자열 모델의 `otherNo`, `txNo`, `requestNo`, `reason`은 JSON 값이 null이면 빈 문자열로 매핑한다. `after`는 null을 그대로 유지한다. `at`은 DB에 저장된 오프셋 없는 로컬 시각이다.
- M22의 보내는 계좌와 받는 계좌는 `fromAccountNo`, `toAccountNo`를 사용하거나 기존 규칙대로 이체출금은 `accountNo → otherNo`, 이체입금은 `otherNo → accountNo`로 표시한다. 상대 이름은 제공하지 않는다. `name`에는 원장 메모 또는 거래 유형을 쓴다.
- 완료 건의 `at`은 DB1 원장 사본의 `occurred_at`이다. 처리중·거절 건은 요청의 `created_at`을 쓰며 `entryId`, `after`, `txNo`는 null이다. 거절 사유의 운영 저장 계약이 확정되기 전까지 `reason`은 null이다.
- 완료 건은 원장 사본에서 읽고, 계좌와 `result_tx_no`가 일치하는 완료 요청의 번호만 붙인다. 처리중·거절 요청만 별도로 합친다. 원장 미연결 건과 이체입금의 `requestNo`는 null일 수 있다. 금액이나 시각이 같아도 연결을 추정하지 않는다.
- 정상 소유 계좌에 거래가 없으면 `200 []`를 반환한다. 존재하지 않는 계좌·거래와 다른 회원의 계좌·거래는 동일한 `404 RESOURCE_NOT_FOUND`다. DB 계약 누락·장애는 `503`으로 반환한다. 거래 시각 내림차순, 동시각에는 원장 행 우선 및 각 행 ID 내림차순이다. 페이지 사이에 새 행이 추가되면 OFFSET이 밀려 중복 또는 누락이 발생할 수 있다.
- 기존 DB2 `/balance`, `/entries?beforeEntryId=...`와 요청 조회 API는 그대로 사용한다.

### 원장 사본 동기화 연결 지점

거래 직후와 장애 복구 시 DB2의 `entry_id`, `tx_no`, 금액·잔액·상대 계좌·메모를 DB1 사본에 반영한다. DB2 `created_at`은 DB1 `occurred_at`이고, DB1 `created_at`은 최초 사본 저장 시각이다. 계좌 사본에는 비밀번호 해시가 포함되지 않는다. 팀 요구사항에 따라 매일 서울 시간 00시 전체 사본 동기화와 대사는 다음 단계다. 발신 계좌의 최초 사본 공급, 기존 이력의 보완, 실제 앱 권한 및 `transfer_intent`·`ledger_request_link` 운영 계약이 필요하다.

## 팀 검토용 파일

- 이 PC 서버1의 물리 DB `db2`에서 읽기 전용으로 메타데이터를 확인했다. `public.transfer`에는 엔티티의 9개 컬럼이 있고 연결 계정은 `status`, `result_tx_no`를 갱신할 수 있었다. 이 계정에 보이는 테이블 목록에는 `account`, `transfer_intent`가 없었다. 후보 메타데이터 테이블을 공유 DB에 생성하지 않는다.
- 서버2의 팀 `src/main/resources/db/init.sql`에는 `account`, `ledger`, `restriction`이 있고 `ledger_request_link`는 없다. 기존 거래 키로 요청번호·승인 참조의 유일성과 이체 두 행의 연결을 같은 트랜잭션에서 보장할 수 있다면 별도 테이블 대신 그 매핑을 사용할 수 있다. 팀 DDL은 앱 계정에 `member, profile, account, ledger, restriction` 전체의 SELECT·INSERT와 전체 시퀀스 권한을 준다. 거래 코드의 원장 쓰기에는 `ledger` 및 승인된 요청 연결 저장소의 INSERT만 필요하다. 서버2의 다른 업무를 고려한 실제 배포용 GRANT는 DB 담당자 확인이 필요하다.
- 현재 `LedgerClient`의 연결 제한은 2초, 응답 제한은 5초다. 운영에서는 서버2 내부 주소와 TLS 신뢰 체인, 서비스 자격 증명 전달·교체, 신뢰된 회원 ID를 확정해야 한다. 서버2가 확정 결과를 반환하지 않으면 서버1은 같은 요청번호를 유지한다.

- `internal-server/src/test/resources/ledger-request-link-proposal.sql`은 DB2의 요청번호·승인번호·거래번호 유일성, 이체 양쪽 연결, 앱 권한의 DDL 후보다.
- `external-server/src/test/resources/transfer-local-schema.sql`은 로컬 DB1 픽스처와 요청 원본 후보 계약이다. 실제 팀 스키마에서 요청 원본을 별도 보관할지 `transfer`에 통합할지, 전송 횟수·거절 결과 보관 정책과 두 컬럼 UPDATE 권한은 별도 승인이 필요하다.
- 기존 거래번호 생성은 30자 이내이며 팀 SQL이 형식 CHECK를 두지 않는다. 운영 발급 형식은 팀 합의 대상이다. 마지막 원장은 기존 `entry_id DESC`를 사용하고, 원장이 없는 계좌는 503으로 처리한다.
- 팀 운영 환경에서의 빈 활성화, 인증 방식, TLS, 승인 시스템, 팀 배포용 DB1 스키마, 운영 대사 및 배포는 이 로컬 검증 범위 밖이다. 팀 소유 SQL과 보안 설정에는 변경이 없다.
