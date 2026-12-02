# 서버2 원장 입출금 및 Fink 계좌 간 이체

## 구현 범위와 실행 조건

서버2 코드의 패키지는 `com.bank.internal.ledger`다. 입금·출금·이체 등록, 잔액·원장 내역·요청 결과 조회를 다룬다. 서비스 호출 인증, 실제 DB1의 DDL과 권한, 요청번호 저장 계약이 확인되기 전까지 원장 실행을 열지 않는다. 앱 고객의 JWT 또는 `ROLE_CUSTOMER`만으로 내부 호출을 허용할 수 없다.

현재 `LedgerCallerVerifier`, `LedgerRequestStore`, `LedgerDepositVerifier`의 운영 구현체는 등록되어 있지 않다. 기존 Spring Security가 먼저 요청을 차단할 수 있다. 요청이 Controller에 도달했더라도 호출 검증기가 없거나 DB1 연결 계약이 준비되지 않았으면 `LEDGER_NOT_READY`를 반환한다. 서버1의 입출금 POST는 기존 `503 CORE_NOT_CONNECTED`를 유지한다.

## 임시 내부 API 계약

공통 접두사는 `/internal/ledger`다. 아래 경로는 팀 검토용이다. 요청 회원 ID는 검증된 서버 호출의 회원 컨텍스트에서 추출한다. 요청 JSON이나 쿼리에서 회원 ID를 받지 않는다.

| 메서드와 경로 | 입력 | 성공 응답 |
| --- | --- | --- |
| `POST /transfers` | `requestNo`, `accountId`, `requestType`, `amount`, 입금에만 `depositReference`, 이체에만 `toAccountNo` | `200`, 해당 요청의 원장 결과. 이체는 입금 쪽 `recipientTxNo`도 반환한다. 같은 요청의 재전송에는 같은 번호를 반환한다. |
| `GET /accounts/{accountId}/balance` | 계좌 ID | `200`, 마지막 원장 행의 `balanceAfter`를 포함한 결과 |
| `GET /accounts/{accountId}/entries` | 계좌 ID, 선택 항목 `beforeEntryId`, `size` | `200`, `entryId` 내림차순 배열. `size` 기본값 20, 최대 100. 다음 페이지는 이전 배열 마지막 `entryId`를 `beforeEntryId`로 보낸다. |
| `GET /accounts/{accountId}/requests/{requestNo}` | 계좌 ID, 원 요청번호 | `200`, 해당 요청에 연결된 원장 결과 |

입금 요청 예시

```json
{
  "requestNo": "RQ-TEST-001",
  "accountId": 1,
  "requestType": "입금",
  "amount": 300,
  "depositReference": "APPROVAL-TEST-001"
}
```

`requestType`은 `입금`, `출금`, `이체` 중 하나다. 요청 금액은 1원 이상, 최대 18자리 정수다. `depositReference`는 입금에만 보낸다. 입금 승인 원본은 회원·계좌·금액과 일치해야 하며, 원장 채널도 승인 원본에서 가져온다. 유효한 승인은 원장 등록 시점에 신뢰할 수 있어야 한다. 취소 가능한 승인이라면 소비 또는 상태 확인에서 생기는 경쟁 조건도 승인 연동 계약에 포함한다.

성공 응답 필드는 `requestNo`, `entryId`, `txNo`, `accountId`, `entryType`, `amount`, `balanceAfter`, `channel`, `occurredAt`이다. `amount`는 원장 부호를 사용한다. 출금은 음수다. 잔액과 목록 조회의 `requestNo`는 null이다. `txNo`는 임시로 `TX-`와 UUID의 일부로 30자를 사용하며 실제 발급 규칙은 팀에서 합의한다.

오류는 Controller 기준으로 `{ "code": "...", "message": "..." }` 형식이다.

| 상태 | 의미 |
| --- | --- |
| 400 | 필수 값·요청 유형·금액·조회 범위 또는 JSON이 잘못됨 |
| 403 | 서비스 호출 검증 실패 또는 입금 승인 확인 실패 |
| 404 | 대상 계좌나 요청이 없거나 확인된 회원의 소유 범위 밖에 있음 |
| 409 | 출금·이체 제한, 잔액 부족, 잔액 범위 초과, 요청 내용 충돌, 입금 승인 참조번호 재사용 |
| 503 | 연동 미준비 또는 DB 동시 처리 충돌. `LEDGER_RETRY`면 동일 요청번호와 동일 본문으로 전체 요청을 재시도한다. |

## 원장 처리와 DB1 확인 항목

1. 인증 결과에서 얻은 회원 ID와 계좌 ID를 DB1 `account`에서 함께 조회한다.
2. DB1이 이미 보관한 요청번호의 거래가 있다면, 회원·계좌·유형·금액·입금 승인 참조가 일치하는 경우 기존 결과를 반환한다.
3. 새 입금은 승인 원본과 승인 참조 재사용을 검사한다. 새 출금은 동결 상태를 확인한 뒤 마지막 `ledger.balance_after`를 기준으로 계산한다.
4. 원장에는 새 행을 `INSERT`한다. 요청번호와 새 거래번호의 링크도 같은 트랜잭션에서 `INSERT`한다. 둘 중 하나가 실패하면 모두 롤백되어야 한다.

매핑 근거는 `Fink-테이블-정의서 (1).pdf` 2~3쪽의 DB1 `account`, `ledger`, `restriction`이다. PDF의 원장에는 서버1 `request_no` 컬럼이 없다. 서버1의 요청번호 UNIQUE는 DB1의 중복을 막을 수 없으므로, 운영 링크 매핑은 실제 DDL 또는 별도 저장 계약이 확인되어야 한다. DB1에서는 범위에 맞는 요청번호, 거래번호와 승인 참조 유일성, 트랜잭션 참여를 확인한다. 테스트 전용 `ledger_request_link`는 이 조건을 검증하는 픽스처다.

- 마지막 원장 행은 임시로 `entry_id` 내림차순으로 조회한다. 실제 원장에 적용하려면 계좌 내 기록 순서와 키 발급 규칙을 확인한다. 원장 기록이 없는 계좌는 확정된 개설 잔액 규칙이 생길 때까지 503으로 처리한다.
- 제한의 임시 해석은 같은 계좌·범위의 나중 해제가 `releases_id`로 해당 출금 동결을 가리켜야 해제되는 방식이다. 알 수 없는 범위나 상태가 있으면 출금을 막는다. 복합 제한 범위와 최신 상태 결정 규칙은 팀과 실제 데이터 정의에서 확인한다.
- 원장과 링크 저장은 PostgreSQL `SERIALIZABLE` 트랜잭션으로 묶는다. 동시 갱신에서 PostgreSQL이 한 트랜잭션을 취소하면 새 트랜잭션에서 잔액을 다시 확인해야 한다. 이 정책은 원장 및 제한에 영향을 주는 다른 작성 경로와 함께 검증해야 한다. 행 잠금 방식은 PostgreSQL의 `SELECT FOR UPDATE`에 별도 `UPDATE` 권한이 필요한 점을 고려한다. [PostgreSQL 트랜잭션 격리](https://www.postgresql.org/docs/current/transaction-iso.html) · [PostgreSQL 권한](https://www.postgresql.org/docs/current/ddl-priv.html)
- 적용 전에 실제 로컬 DB1의 테이블·인덱스·제약·시퀀스 권한과 엔티티 매핑을 확인한다. 실제 DB에서는 Hibernate 자동 DDL이 실행되지 않도록 설정을 확인한다.

## 서버1 연결 준비

1. 승인된 서버 간 인증과 전송 경로를 확정한다. 서버1 고객 인증과 서버2 서비스 인증은 각각 필요하다. 사본 조회와 서버 간 업무 연계의 최종 경로는 팀이 정한다.
2. 기존 서버1 `TransferService.create`가 사용하는 입력 검증을 유지한다. 인증된 회원 컨텍스트와 필요한 입금 승인 참조를 승인된 요청 방식으로 넘긴다.
3. 서버1이 같은 시도의 `requestNo`를 보존하고, 타임아웃이나 결과 유실 시 이 번호로 서버2 결과를 확인한다. 서버2 성공 응답의 `txNo`를 DB2 요청 결과에 연결하되, 실패·재시도 및 서버1 상태 반영 계약은 실제 DDL에 맞춰 정한다.
4. 서버1의 POST 503 차단은 이 조건과 실제 DB1 검증을 마친 뒤 해제 여부를 결정한다.

## API-03 내부 계좌 이체 계약

서버1 고객 API는 기존 `POST /api/customer/transfers`와 단건·목록 GET을 사용한다. 서버2는 기존 `POST /internal/ledger/transfers`와 요청번호 GET을 사용한다. 이체에 쓰는 공통 요청 항목은 다음과 같다.

```json
{
  "requestNo": "RQ-TEST-TRANSFER",
  "accountId": 1,
  "requestType": "이체",
  "amount": 300,
  "toAccountNo": "110-2000"
}
```

- `accountId`는 보내는 계좌의 내부 ID다. 받는 계좌는 Fink DB1의 `account.account_no`에서 찾는다. 계좌번호는 임시 계약상 최대 20자의 숫자 또는 숫자 그룹 사이에 하이픈이 있는 문자열이다. 접수 값의 하이픈을 그대로 유지한다. 이체 요청에 `toBank` 값을 지정하면 400을 반환한다.
- 서버1은 유효한 이체 요청에도 원장 연동 전까지 `503 CORE_NOT_CONNECTED`를 반환한다. 기존 단건·목록 조회는 보내는 계좌의 소유 조건을 적용하며, 저장된 이체 요청에는 `toAccountNo`도 반환한다.
- 서버2는 본인 소유인 보내는 계좌와 존재하는 받는 계좌를 확인한다. 두 ID가 같으면 400을 반환한다. 보내는 계좌에 출금 또는 이체 동결이 있으면 `409 TRANSFER_RESTRICTED`를 반환한다. 그다음 두 계좌의 잔액을 확인한다. 원장 이력이 없는 계좌는 개설 잔액 규칙이 확정될 때까지 503으로 처리한다.
- 하나의 `SERIALIZABLE` 트랜잭션에서 보내는 계좌에 음수 `이체출금`, 받는 계좌에 양수 `이체입금`을 추가한다. 이후 두 거래번호를 같은 요청번호에 연결한다. 어느 INSERT에서든 실패하면 전부 롤백한다. 이체 입금은 독립 입금 승인 API의 흐름을 거치지 않는다.
- 서버2 200 응답의 `txNo`와 `balanceAfter`는 보내는 계좌 기준이다. `recipientTxNo`는 받는 원장 행을 가리킨다. 같은 회원·보내는 계좌·받는 계좌번호·금액·요청 유형으로 재요청하면 두 거래번호를 그대로 반환한다. 같은 요청번호로 받는 계좌번호, 금액 또는 거래 유형을 바꾸면 409를 반환한다. 다른 계좌나 회원의 요청은 소유권 정책에 따라 404를 반환한다.

PDF의 DB1 `ledger`에는 요청번호나 두 원장 행을 연결하는 컬럼이 명시되어 있지 않다. 격리 테스트의 `ledger_request_link`에만 수신 계좌 ID·번호와 수신 거래번호를 추가했다. 운영 저장소가 두 행을 같은 트랜잭션에 연결할 수 있다고 명시해야 이체 경로를 사용할 수 있다. 고객 호출 검증은 기존 서비스 인증 조건을 계속 적용한다.

실제 연동 전에는 DB1 연결 테이블과 유일성 제약, `이체입금` 유형 명칭, 거래번호 발급 방식, 계좌번호 형식, 동결·해제 적용 범위를 대조한다. 서버1 DB2의 기존 `result_tx_no` 한 칸에 두 결과를 어떻게 연결할지도 팀이 정해야 한다.

## API-02-02 이후 검토 항목

- 실제 DB1의 `ledger` 스키마, 제약 조건, 인덱스와 권한을 현재 매핑과 대조한다.
- 실제 DDL을 확인한 뒤 운영 `LedgerRequestStore`를 구현하고 원장과 같은 트랜잭션에 참여하는지 확인한다.
- 입금 승인 원본과 연동해 승인 여부, 계좌, 금액 및 참조번호 재사용을 검증한다.
- SQLSTATE `23505`를 발생시킨 제약을 기준으로 요청번호, 거래번호, 승인 참조번호 충돌을 구분한다. 현재는 공통 `LEDGER_RETRY` 응답을 유지한다.
- 잔액과 원장 목록을 읽을 때 `LedgerRequestStore` 등록을 요구하는 현재 차단 조건을 별도로 검토한다.
- 감사 로그의 담당 서버와 기록 시점을 확인한 뒤 연동한다.
- 서버1에서 타임아웃 및 재시도 가능한 오류에 동일 요청번호와 동일 본문을 사용하는 처리를 연결한다.

## 테스트 실행

서버2 폴더에서 `.\gradlew.bat test`를 실행하면 Service와 Controller 테스트를 실행한다.
PostgreSQL 통합 테스트는 별도로 준비한 5432 이외의 로컬 테스트 인스턴스에서만 실행한다.
`fink_api0201_test` DB와 `fink_test_admin`, `fink_ledger_app` 테스트 전용 계정이 필요하다.
테스트 포트는 `FINK_LEDGER_TEST_PG_PORT`로 지정하고, 두 비밀번호는 각각
`FINK_LEDGER_TEST_ADMIN_PASSWORD`, `FINK_LEDGER_TEST_APP_PASSWORD` 환경 변수로 전달한다.
`ledger-test-schema.sql`은 테스트 시작 때 해당 DB의 픽스처 테이블을 다시 구성한다.
