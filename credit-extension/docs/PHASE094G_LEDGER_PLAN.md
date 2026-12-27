# PHASE 09-4G-1 실제 원장 통합 변경 승인안

기준 `hyunmin/6569ea5ea79eedb35042c1180ca57dceb8159ca3`. 작업 트리 clean, 저장된 origin/hyunmin 대비0/0. fetch하지 않았으므로 원격 서버의 추가 변경까지 확인한 것은 아니다. 이 문서는 변경 계획이며 서버2/DB2와 새 API는 아직 수정·생성하지 않았다. 기존 E/F 구현과 V018~V021을 다시 작성하지 않는다.

## 1. 실제 코드에서 확인한 현재 계약

| 근거 | 현재 동작과 제한 |
|---|---|
| internal-server/src/main/java/internal/ledger/LedgerService.java:58 | create는 REQUIRES_NEW/SERIALIZABLE. 기존 성공 키는 소유권/금액/유형/승인참조/수취인 일치 후 반환. 신규는 비밀번호 검증과 일반 입금 승인 원본 또는 출금 동결/잔액 검증 필요 |
| 같은 파일:188,201 | readRequest/readPosting은 회원·계좌·요청번호로 확정 결과 조회. requestNo 최대30자. readPosting에는 원장 txNo·금액·방향·계좌/소유자가 포함됨 |
| internal-server/src/main/java/internal/ledger/LedgerRepository.java:73 | lockDebit는 -accountId의 공유 advisory lock이며 동결 변경의 배타 advisory lock과 충돌시킴. 계좌 잔액 직렬화를 위한 배타 행 잠금으로 설명하면 안 됨 |
| LedgerAccountAuthentication.java:62 | 4자리 비밀번호, DB2 소유 계좌 BCrypt, Redis 실패/검증 lease 확인. 실패 횟수 변경은 금융 rollback과 별개. Redis 미구성은 거부. 기존5회/30분은 코드상 임시 정책이며 새 운영 정책으로 확정하지 않음 |
| LedgerDepositVerifier.java 및 JdbcLedgerRequestStore.java | 승인 원본의 참조/회원/계좌/금액 일치, ledger_request_link와 원장이 같은 DB2 트랜잭션. 일반 educational_deposit_approval을 여신 승인으로 위장할 수 없음 |
| internal-server/src/main/resources/db/ledger-transfer-write.sql | ledger_request_link.request_no varchar(30) PK, tx_no UNIQUE/FK, deposit_reference UNIQUE. 기존 fink_ledger_app에는 SELECT/INSERT, 일반 입금 승인 원본은 일부 SELECT만 허용 |
| internal-server/src/main/java/internal/security/SecurityConfig.java | HTTPS+서버1 인증서 CN external-server일 때만 opt-in POST /internal/ledger/transfers 허용. 신규 여신 경로는 현재 deny |
| external-server/src/main/java/external/transfer/LedgerTransferHttpClient.java | 서버1 internal SSL bundle, 서버 이름 검증, 고정 서버2 경로, 2초 연결/5초 응답, 응답 유실은 RESULT_UNCONFIRMED. 여신에 일반 이체 API를 재활용하지 않음 |
| AccountEntity.java/AccountSummary | 계좌 lifecycle/해지 원본 없음. 계좌 행 존재를 ACTIVE로 바꾸지 않음 |
| credit의 V021/FinkFundingWorker/FinkFundingRepository | 영속30자 CF번호·계약 예약·claim/fencing·전송 전 UNKNOWN·조회 우선 프로토콜 존재. 실제 Bank/Booking은 미구성. REPAY는 요청액 전체를 원금으로 검사하여 일반 상환에 부적합 |

기존 FDS V2 판정/사건과 Shadow 기록은 분리한다. FDS 서버에 새 위험 판정 모델이나 정상 fixture를 연결하지 않는다.

## 2. 제안 통신 구조와 접근 주체

고객 JWT/직원 쿠키·CSRF는 서버1에서 끝낸다. 고객이 보내는 회원 ID/직급/FDS 정상 헤더는 신뢰하지 않는다. credit은 서버1이 검증한 안정 identity UUID만 사용한다.

자금 실행 경로: 고객→서버1→credit 예약, 고객 계좌 인증→서버1→서버2의 단일 요청 인증 위임, credit Worker→서버1의 고정 자금 backchannel→서버2의 전용 여신 원장 API→서버1→credit. credit에서 서버2 직접 호출/DB2 SQL은 금지한다. 각 HTTPS 구간은 별도의 신뢰 CA/bundle과 정확한 서버 신원 검증을 사용한다. 새로운 내부 경로는 기본 비활성이고 trust-all/범용 URL 프록시는 없다.

다음은 **승인 후 생성할 API 계약**이며 현재 호출 가능한 API 목록이 아니다.

| 서버 | Method/경로 | 허용 주체와 목적 |
|---|---|---|
| 서버1 | POST /api/customer/credit/contracts/{id}/funding-authorizations | 기존 고객 JWT·소유권/계약/현재 제한 확인. 계좌 비밀번호는 TLS 요청 메모리로만 처리하고 DB2에 위임 인증 요청 |
| 서버1 | POST /internal/credit-platform/funding/execute | credit 전용 client 인증서. 등록된 intent/승인/위임과 본문 일치 검증 후 서버2 고정 경로 호출 |
| 서버1 | POST /internal/credit-platform/funding/lookup | 같은 mTLS 주체. body의 member/party/contract/account/requestNo를 검증하고 결과만 조회 |
| 서버2 | POST /internal/ledger/credit/authorizations | 서버1 인증서만. 기존 비밀번호 검증기를 호출하고 한 요청에 결합된 단기 인증 위임을 저장 |
| 서버2 | POST /internal/ledger/credit/execute | 서버1 인증서만. DRAW 또는 GENERAL_REPAY 및 신뢰 승인/위임 검증. 범용 입금 API가 아님 |
| 서버2 | POST /internal/ledger/credit/lookup | 서버1 인증서만. 동일 본문/operation/requestNo의 확정 원장 또는 명시적 부재/미확정/거절 조회 |
| 서버2 | GET /internal/ledger/credit/accounts/{member}/{account}/state | 서버1 인증서만. 회원/계좌 상태·소유권·계좌 버전·동결을 현재 원본에서 읽음 |

조회는 POST라도 금융 변경을 하지 않는다. 조회 전용 요청에 비밀번호 재입력을 요구하지 않지만 원래 회원/계좌/요청 소유권은 확인한다. 승인 만료나 현재 잔액 변화로 이미 확정된 성공을 거절로 바꾸지 않는다.

신규 요청에는 operationId(credit intent_id), contractId, partyId, 원 회원 subject, accountId, requestNo, 방향, 정수 amount, KRW, approvalId, 인증위임 참조, canonical payload hash를 결합한다. 명시적 필드 순서/단위로 정규화하고 password/OTP는 해시에 포함하거나 저장하지 않는다. requestNo는 V021의30자를 유지하고 재시작/timeout에도 새로 만들지 않는다. DB2 기존 요청번호와 충돌하면 신규 송금 번호를 즉석 재발급하지 말고 충돌/검토 처리한다.

## 3. 서버2 기존 파일별 변경 승인 요청

아래 Java 경로의 앞부분은 `internal-server/src/main/java/`다.

| 파일 | 변경 필요성과 최소 범위 |
|---|---|
| internal/ledger/LedgerService.java | 기존 create의 비밀번호/입금 승인 검증을 그대로 두고, 검증된 여신 승인·위임 객체만 받는 전용 트랜잭션 진입점 추가. 공통 잔액·원장·링크 처리를 필요한 최소 helper로 재사용. 임의 boolean bypass/password=null 우회 금지 |
| internal/ledger/LedgerRepository.java | 기존 동결 advisory lock 계약을 유지하면서 전용 금융 경로에 계좌 잔액/상태 행 잠금 및 상태 조회 추가. 모든 여신 방향에서 계좌 잠금과 SERIALIZABLE 실패를 처리. 기존 일반 거래와 경합도 검증 |
| internal/ledger/LedgerAccountAuthentication.java | 기존 verify/실패 횟수/Redis lease 불변. 성공 시 단일 요청 위임 발급 경계만 추가. 성공 응답에 비밀번호/hash 미포함, Worker 재실행은 비밀번호를 재생하거나 저장하지 않음 |
| internal/ledger/LedgerDepositVerifier.java | 일반 입금 검증 계약 불변. 기존 구현을 여신과 무조건 OR하는 방식 금지. 여신 검증은 새 CreditFundingApprovalRepository가 수행하며 기존 interface 변경은 필요할 경우에만 별도 명시 |
| internal/ledger/LedgerRequestStore.java | 기존 Link/일반 이체 계약 유지. credit metadata는 새 sidecar로 저장하므로 기존 interface의 필수 변경을 우선 피함 |
| internal/ledger/JdbcLedgerRequestStore.java | 기존 insert/find를 그대로 재사용. 새 승인·sidecar 저장이 동일 DataSource/트랜잭션인지 검증. 독립 commit/두 번째 DB 연결 금지 |
| internal/security/SecurityConfig.java | 위 정확한 Method/경로만 별도 opt-in 서버1 mTLS 허용. 기존 TRANSFER_PATH/CN 정책은 보존 |
| internal/account/AccountEntity.java 및 계좌 상태 조회/개설 서비스 | lifecycle 원본과 버전 노출. 아래 신규 상태 표 방식이면 Entity 변경을 피하고 전용 repository를 우선 사용. 기존 계좌 생성과 상태 생성의 원자성이 필요하여 개설 서비스 변경 승인이 필요 |
| internal/ledger/LedgerTransferController.java | 기존 동작 변경 불필요. 회귀 검증 대상만 포함하며 여신을 기존 이체 타입으로 넣지 않음 |

신규 Java 파일(동일 base):

- `internal/ledger/CreditFundingController.java`: 위 전용 HTTP 요청/응답·오류 변환.
- `internal/ledger/CreditFundingService.java`: 승인/위임/소유권/동결/lifecycle/결과조회와 금융 트랜잭션 조정.
- `internal/ledger/CreditFundingApprovalRepository.java`: 요청에 결합된 승인·위임·결과 sidecar의 잠금/영속성.
- `internal/ledger/dto/CreditFundingRequest.java`, `CreditFundingResult.java`: 기존 LedgerPosting을 검증 가능한 결과 envelope로 제공.
- `internal/account/CreditAccountStateRepository.java`: 상태 원본 조회. 기존 행 존재를 상태로 대체하지 않음.
- 대응 테스트는 `internal-server/src/test/java/internal/ledger/CreditFundingIntegrationTest.java`, `CreditFundingSecurityTest.java`, `CreditFundingRecoveryPostgresTest.java`.

위 경로는 수정 허용 목록 제안이다. 불필요한 기존 interface 변경은 구현 시 제거하되 범위가 늘면 다시 승인받는다.

## 4. 필요한 DB2 DDL/GRANT 승인안

기존 init.sql은 seed/보정 DML을 포함하므로 기존 DB에 다시 실행하지 않는다. 승인 후 새 `internal-server/src/main/resources/db/credit-funding.sql`만 작성한다. 이번에는 SQL 파일 작성/실행 및 DB2 접속을 하지 않았다.

| 신규 표 | 핵심 컬럼·제약 |
|---|---|
| public.credit_account_lifecycle | account_id PK/FK account, state(ACTIVE/CLOSED/UNKNOWN), version 양수, effective_at, source_reference NOT NULL. 상태 이력은 별도 append-only history. UNKNOWN 기본, 기존 계좌 일괄 ACTIVE 금지 |
| public.credit_funding_authorization | authorization_id UUID PK, operation_id UNIQUE, contract/party UUID, member_id/account_id FK, request_no varchar(30) UNIQUE, kind(DRAW/GENERAL_REPAY), amount numeric(18,0)>0, currency=KRW, payload_hash bytea32, issued_at/expires_at, policy/source 참조. 승인 원본 불변 |
| public.credit_account_delegation | delegation_id UUID PK, authorization_id UNIQUE/FK, 요청 동일 본문 hash, 인증 계좌/회원, credential_version, issued_at/expires_at, consumed_tx_no UNIQUE/FK ledger(tx_no). 비밀번호·OTP·hash 원문 저장 없음 |
| public.credit_funding_result | operation_id PK/FK 승인, request_no UNIQUE/FK ledger_request_link, tx_no UNIQUE/FK ledger, direction/amount/계좌/회원/승인 참조, committed_at. 원장과 같은 DB2 트랜잭션에서 삽입. 성공 후 수정·삭제 불가 |

최종 거절을 명시적으로 확정하는 경우에는 별도 결과 상태/거절 사유를 영속 저장하고 성공/거절 상호 배타 및 원장 FK의 상태별 CHECK를 둔다. 상태 저장 전 단순404/네트워크실패를 영구 거절로 해석하지 않는다. 계좌 상태·성공 결과·승인 원본의 불변식은 앱 검증뿐 아니라 FK/UNIQUE/CHECK/불변 trigger로 보장한다.

소유자는 기존 DB2 DDL 관리 계정으로 확정한다. 기존 SQL에 명시된 `fink_ledger_app`에는 상태 표 SELECT, 승인/위임의 필요한 SELECT·INSERT 및 위임 소비 컬럼의 제한된 UPDATE, 결과 SELECT·INSERT만 제안한다. 승인 immutable 필드 UPDATE/DELETE, lifecycle 직접 UPDATE, DDL/TRIGGER 권한은 부여하지 않는다. `PUBLIC` 권한은 회수한다. 새 sequence가 필요하면 해당 sequence에만 USAGE를 준다. credit 서비스 계정에는 **DB2 접속/권한을 주지 않는다**. 실제 운영 계정이 fink_ledger_app인지 배포 담당 확인 후 GRANT 대상을 확정하며 자격정보는 출력하지 않는다.

계좌 상태의 신규 등록은 기존 계좌 개설 트랜잭션과 같은 범위의 제한된 `credit_account_state_on_open` 함수로만 수행하고 fink_ledger_app에는 해당 EXECUTE만 제안한다. 함수는 해당 개설 요청 참조/실제 생성 계좌와 버전을 검증한다. 원래 계좌 행에 없는 상태를 읽기 API에서 임의로 만들어 채우지 않는다. 해지 전이 함수/권한은 실제 해지 정책과 담당 경로를 확정한 뒤 별도 허용하며 상태 표 전체 UPDATE 권한을 주지 않는다.

승인 원본은 인증된 서버1 명령과 credit reservation을 대조한 신규 서비스만 등록한다. 일반 앱 계정의 기존 광범위 권한이 남아 있으면 DB 보호를 과장하지 않고 역할 분리/전용 EXEC 함수 필요성을 격리 검증 후 추가 보고한다. 신뢰 경계 밖 클라이언트가 승인 표에 쓰는 계정은 제공하지 않는다.

계좌 lifecycle의 기존 데이터 backfill 근거와 CLOSED 전이/해지 정책은 팀의 확정이 필요하다. 신규 테스트 데이터는 명시적으로 ACTIVE를 생성하되 운영 데이터의 정상 상태 증거라고 주장하지 않는다. 기존 계좌 삭제나 임의 해지 기능을 새로 만들지 않는다.

## 5. 금융 처리·복구 계약

1. 기존 인증 주체/계약/계좌를 확인하고 멱등 요청 범위를 확보한다. 고객 일반 상환 동의와 요청 금액을 기록한다.
2. credit DB에서 request scope→계약→intent/채무/예약의 일정한 순서로 잠근다. 같은 성공 키는 본인 확인 후 기존 결과를 반환한다. pending 키의 다른 본문은 거부한다. DRAW 한도와 상환 대상 채무를 예약한다.
3. 실제 계좌 인증은 서버1을 통해 서버2 기존 verify를 한 번 호출한다. 실패/잠금 정책은 그대로 적용한다. 단일 요청 위임은 계좌 credential_version·계약·방향·정수금액·요청번호·짧은 유효기간에 결합한다. 유효기간은 현재 상품 정책에 없는 보안 설정이므로 구현 전 확정한다.
4. Worker는 새 전송 전 원격 결과를 조회한다. PREPARED만 정책 재확인 후 UNKNOWN을 **먼저 커밋**하고 전송한다. UNKNOWN/NOT_FOUND는 자동 새 요청/새 번호로 재송금하지 않는다. 원격이 확정 부재·미사용 승인임을 증명하기 전에는 예약을 유지한다.
5. DB2는 신뢰 승인/인증 위임→계좌 상태/동결잠금→기존 요청번호 결과 재검증→현재 정책/잔액 검증→원장/ledger_request_link/여신 sidecar/위임 소비를 같은 SERIALIZABLE 트랜잭션으로 commit한다. DRAW는 기존 예금 입금, GENERAL_REPAY는 기존 예금 출금이다. 여신 서비스는 ledger에 직접 DML하지 않는다.
6. credit Bank는 실제 원격 결과의 operation/contract/party/원 회원/계좌/금액/방향/KRW/승인/원장 참조를 모두 대조한다. 기존 Worker.matches의 일부 필드 검사만으로 전체 승인 증명을 완료했다고 표현하지 않는다.
7. Booking은 credit 계약→intent/lease→채무/원장계정의 일관된 잠금으로 현재 fencing token을 확인한다. 원격 성공을 증명한 영속 결과와 동일 operation_id의 로컬 분개를 조회한다. 신규 분개/채무·원금/충당결과/예약 소비/CREDIT_COMMITTED를 **같은 credit DB 트랜잭션**으로 확정한다. UUID만 생성해 성공 결과로 저장하지 않는다.
8. 원격 성공 후 로컬 rollback은 REMOTE_CONFIRMED/HELD 상태로 복구한다. 로컬 commit 후 응답 유실은 기존 operation의 확정 분개를 조회한다. stale Worker는 로컬 기장도 거부하도록 Booking 함수 안에서 lease를 검증해야 한다. V021 record_fink_funding의 사후 fencing만으로 충분하지 않다.
9. 후속 실제 조회와 로컬 분개/원금·예약 대사를 통과해야 RECONCILED다. 일부 실패/미확정은 예약을 임의 해제하거나 자동 역거래하지 않는다. 처리/대사는 각각 기존3회 상한을 유지하고 초과 시 직원 검토로 보낸다. 조회/수동 복구 API는 지급 재실행 권한과 분리한다.

DB2의 동결 lock과 신규 자금 계좌 잠금 순서는 모든 경로에서 일치시킨다. credit DB 잠금을 유지한 채 HTTP를 호출하지 않는다. 기존 은행 입금/출금/이체와의 동시성은 SERIALIZABLE abort·요청번호 유일성·결과 조회로 검증하며 재시도 때 새 번호를 만들지 않는다. 서로 다른 DB의 commit은 한 트랜잭션이 아니다.

FDS/소명은 서버1의 실제 현재 사건 상태를 재확인하고 DB2의 동결 제한은 실행 트랜잭션에서 직접 검사한다. DB1 FDS 조회와 DB2 쓰기 사이의 분산 경쟁은 여전히 존재한다. 60초 관측만으로 이를 해결했다고 주장하지 않으며 승인 철회/동결 전파·실행 시 재검증 경계를 팀과 확정한다. Shadow 결과는 사용하지 않는다.

## 6. credit Bank/Booking 준비와 신규 migration 필요성

기존 FinkFundingWorker.Bank/Booking 및 FinkPlatformClient의 제한된 HTTPS 패턴을 재사용한다. 준비 가능한 작업은 아래 요청/응답 계약·검증 순서·격리 검증 경계를 확정하는 것이며, 아직 없는 서버2 API를 호출하거나 Bean에 Mock을 등록하지 않는다.

- Bank의 구현은 고정 서버1 funding endpoint만 사용하고 timeout/비정상 응답/JSON 불일치/출처 불명확을 UNKNOWN으로 처리한다. 성공 여부뿐 아니라 모든 binding을 확인한다. 테스트 정상 응답을 실제 서버 결과로 저장하지 않는다.
- Booking의 구현은 V021을 수정하지 않고 V022 이후 새 보안 함수로 연결한다. 실제 party 전용 원장 계정과 은행 연동 정산계정을 사용한다. 독립 테스트 예금에 현금을 복제하지 않는다. 정산계정의 계정 종류/차대변 매핑은 기존 계정체계와 함께 구현 전 검토한다.
- **일반 상환 gap:** V021은 amount<=used_principal 및 원금 delta=-amount를 강제한다. 이자 포함 상환에 재사용하면 안 된다. 새 거래 kind/버전으로 은행 출금 총액과 연체이자/일반이자/원금 충당을 분리하고, principal_delta는 원금 충당액만 검사한다. 기존 principal 전용 REPAY와 과거 결과는 보존한다.
- 상환 시 해당 계약의 미확정 상환 예약을 차감해 이중 채무 소멸을 막는다. 연체이자→미납 일반이자→원금 순서로 충당하고 이자 납부로 한도를 복원하지 않는다. 다른 금융 경로도 같은 예약을 고려해야 한다. 원격 처리 중 스케줄러/다른 납부가 채무를 바꾸는 경합은 계약 잠금/충당 예약과 실행 시 재검증으로 처리한다.
- 승인된 충당 미리보기와 실제 충당이 달라질 때 재동의가 필요한 범위, 상환 최대치 예약 및 만기/청구 동시 처리 기준은 구현 전에 명시한다. 기존 원금 전용 요청에 우선 채무가 있으면 거절한다. 원격 출금 후 임의 충당/자동 추가 출금으로 해결하지 않는다.
- V019의 실제 ACTIVE 차단을 단순 삭제하지 않는다. 실제 상태 원본/최종 직원 승인·체험 계정 차단/최신 연락처에 결합된 동의와 OTP consume/중복 ACTIVE 및 금융 계정 준비를 한 활성화 트랜잭션으로 검증해야 한다.

실제 Bank/Booking Bean/자동 Worker는 위 계약과 권한 승인이 끝나기 전 미구성을 유지한다. 운영자의 설정만 바꿔 테스트 어댑터를 활성화할 수 있게 하지 않는다. 개발 여신 DB에 V022 이후 적용은 이 변경안 승인과 별개로 대상/백업/실행 승인을 확인한다.

## 7. 남은 서버1·회원 보안 변경 승인안

아래는 `external-server/src/main/java/` 기준이다.

- 신규 `external/credit/CreditFundingController.java`, `CreditFundingClient.java`, `CreditFundingService.java`: 고객 인증·소유권, 단일 요청 계좌 인증 위임, credit↔서버2 고정 backchannel. 현재 일반 transfer client를 범용 프록시로 바꾸지 않음.
- 기존 `external/security/SecurityConfig.java`: 정확한 새 customer/internal funding 경로와 기존 mTLS/CSRF 계약만 확장.
- 기존 `external/credit/CreditIdentityController.java`, 해당 테스트: 실제 직원 DB의 employeeNo와 DemoAccount.isListed를 연계해 체험 계정의 실제 승인 차단. 조회 실패도 거부. 필요 시 RoleRepository fetch 범위 변경은 별도 허용 목록에 포함. 기존 직원 로그인/감사 정책 변경 금지.
- 기존 `external/credit/CreditPlatformSnapshotService.java` 및 서버2/서버1 계좌 DTO: 실제 lifecycle/version을 전달. UNKNOWN은 거부.
- 기존 `external/credit/CreditAgreementSmsService.java`, 신규/기존 platform 조회 DTO: 인증 발송 시 등록 연락처의 불투명 버전/HMAC을 연결하고 OTP 검증/consume 직전 같은 연락처인지 재확인. 전화번호 단순 SHA만 저장하거나 JWT secret을 재사용하지 않음. 현재 MyInfoResponse에는 연락처 버전이 없으므로 해당 DTO와 서버2 ProfileResponse 확장 승인 필요.

현재 MemberService의 일반 프로필 수정은 연락처 변경 경로가 확인되지 않았으나, 이것만으로 미래 변경/회원 재가입까지 불변임을 보장하지 않는다. 여신 OTP를 signup/device 인증 완료로 재사용하지 않는다.

Flutter 선택 계좌 회귀3개는 기존 account_read_screens_test.dart:186 등에서 state.account null로 캐스팅 실패한 기록을 보존한다. 이번 단계에서 Flutter/React 소스·테스트를 수정하지 않는다. 향후 실제 accountId 전달/빈 계좌/인증 epoch 분리를 검증해야 하며 기존 금융 장애 해결로 표현하지 않는다.

## 8. 승인 후 격리 검증 순서와 합격 기준

새 시연기/로그인 화면 대신 기존 Spring 테스트·PostgreSQL 임시 클러스터 도구를 확장한다. 계좌 비밀번호의 Redis 잠금 테스트는 반드시 별도 Redis를 사용하며 공유 Redis는 금지한다. 격리 Redis가 없으면 해당 실제 연동 항목은 미실행으로 남기고 Mock 통과로 대체 보고하지 않는다.

1. DB2 최소 실제 account/member/ledger/request schema+승인된 신규 DDL과 별도 credit 스키마로 기존 데이터/제약 회귀 검증.
2. 실제 Spring 서버1/서버2/credit과 격리 CA/client 인증서로 실제 mTLS 요청. Mock JWT/직원DB 여부와 실제 인증 DB 여부를 구분.
3. 명시적 테스트 회원/ACTIVE 계좌, 은행 잔액300000·한도1000000·원금0→인출500000→은행800000/원금500000/가용500000→상환200000→은행600000/원금300000/가용700000. 실제 양쪽 원장·mapping·reservation/성공결과까지 SELECT로 검증.
4. 실제 미납 이자/연체이자를 추가한 별도 계약으로 총 출금액=충당합계, 원금 충당만큼만 한도복원, 원금 전용 요청 재동의/거절, 초과 채무/잔액/동시 상환 거부.
5. 서로 다른 DB 연결/트랜잭션으로 동일키 중복·다른 본문 충돌·동시 인출/상환·기존 은행 거래와의 경합·은행 계좌 잔액 부족 검증.
6. 테스트 코드만의 실패 주입으로 전송 전 UNKNOWN commit, 원격 commit/응답 유실, 원격 성공/로컬 rollback, 로컬 commit/응답 유실, Worker 재시작/lease 만료/구 Worker 늦은 기장 시도 검증. 각각 실제 분개수1·은행 지급1·동일requestNo·HELD 보존/정당한 소비를 확인.
7. 타회원·인증서 위조/만료·직급 변경·체험 직원·동결/해지/탈퇴·FDS/소명·OTP 재사용/연락처 변경·만기/연체·AI 장애를 검증. 일반 입출금/이체와 기존 이자·만기/분석 회귀를 수행.

이번 G-1은 코드/스키마 변경 승인을 위한 분석이다. 위 정상 시나리오·신규 통합 테스트는 **아직 실행하지 않았다**. 이전 테스트 수치를 이번 실금융 통합 결과로 다시 사용하지 않는다. 변경 범위 승인 후 G-2/H를 진행한다.

## 9. 추가 필수 범위 — 실제 FINK 계약 자동 이자 납부

사용자 추가 요구에 따라 일반 인출/상환뿐 아니라 FinanceJobs의 일별 이자·월별 청구·자동 납부·미납/연체·만기·연장을 보존하고 실제 FINK 계약에서 은행 원장과 연결되는지를 별도 합격 조건으로 둔다. 현재 독립 엔진 성공을 실제 은행 계좌 자동 출금 성공으로 표현하지 않는다.

확인한 코드: `credit-api/src/main/java/credit/workflow/FinanceJobs.java:25`의09:00 이후 AUTO 작업과 `FinanceService.java`의 납부 경계, V011/V014의 pay_finance. 기존 SQL은 contract_payout/customer_account의 독립 예금 원장 잔액을 읽으며, interest_credit_consent는 **이자용 추가 차입 동의**다. 이것만으로 실제 기존 은행 계좌의 반복 자동 출금 권한을 얻는 것은 아니다. 기존 함수나 TEST_FIXTURE를 FINK 고객에 억지로 적용하지 않는다.

### 사전 약정과 승인 범위

- 실제 자동 납부에는 별도의 목적 제한 출금 약정이 필요하다. 실제 회원/계약/계좌/약관·청구 목적/유효기간/회당 상한/철회 버전/인증 증거를 결합하고, 최초 설정 시 기존 계좌 인증 및 승인 절차를 거친다.
- 이자용 한도 인출 동의는 출금 약정과 별도로 관리한다. 출금 동의가 있다고 신규 차입을 허용하거나, 차입 동의만으로 은행 출금을 허용하지 않는다.
- 반복 업무에 단기 계좌 인증 위임을 무기한 재사용하지 않는다. 은행이 승인한 목적 제한 mandate를 검증하는 전용 경로가 필요하다. PIN/OTP를 Worker에 저장·재생하지 않는다. 약정 철회·계좌 변경/해지·회원 탈퇴·인증수단 변경의 효력과 이미 확정된 결과 재조회는 구분한다.
- 이 mandate의 기간/상한/철회·인증 변경 처리 정책은 구현 전에 확정한다. 미구성·불명확 시 자동 출금 차단이며 수동 채무 조회/허용된 상환까지 임의 차단하지 않는다.

### 금융 처리와 원자성

1. FinanceJobs는 업무 기준일 순서대로 이자 확정→청구→09:00 납부→미납/연체 평가를 연결한다. 기존 서울 시각·중복 업무 키와 재시작 복구를 유지한다. TEST/FINK별 금융 재원 어댑터를 분리하고 FINK에 독립 테스트 예금을 생성하지 않는다.
2. 계약·청구별 미납액과 진행 중 납부 예약을 잠근 뒤 영속 operation/requestNo를 확보한다. 같은 업무 재실행/기술 재시도/응답 유실에는 같은 번호를 유지한다. 다음 업무일의 합법적인 재시도는 이전 결과·충당을 확정한 뒤 남은 미납액에만 새 논리 작업으로 생성한다. 전일 UNKNOWN을 방치하고 새 출금을 만들지 않는다.
3. 실제 은행 잔액은 DB2 실행 트랜잭션에서 다시 확인한다. 현금 우선 사용, 부족하면 허용된 범위까지 부분 납부한다. 이자용 차입은 별도 동의·최신 자격·예약 한도가 모두 충족된 경우만 허용한다. 미납 이자를 단순 원금 합산하지 않는다.
4. 현금+이자용 차입을 같이 처리할 경우, DB2의 전용 AUTO_INTEREST 명령이 **같은 DB2 트랜잭션에서** 대출 지급 입금과 이자 출금을 각각 기록해야 한다. 서로 다른 HTTP 입금/출금 두 번으로 원자성을 주장하지 않는다. 은행 결과는 현금 사용액/차입액/납부액/각 원장 참조를 따로 반환한다. 실제 차입액은 credit 예약 상한 이하이고 납부액=현금 사용액+차입액이어야 한다.
5. credit Booking은 같은 credit DB 트랜잭션에서 실제 차입 분개·원금 증가와 이자 납부 분개·청구 충당·예약 소비·결과를 별도로 기록한다. 은행 실행과 credit commit 사이에는 분산 실패가 존재하므로 실제 원격 결과 조회·동일 요청 복구로 처리한다. 은행 성공 후 로컬 실패를 NO_FUNDS나 신규 미납 출금 대상으로 오인하지 않는다.
6. 추가 차입이 FDS/소명/동결/연체/만기로 거부되어도 현금 납부 가능성은 별도로 평가한다. 다만 기존 은행의 동결·출금 제한·계좌 인증 정책이 금지하는 자금은 사용하지 않는다. 알려진 FDS 제한과 실제 동결 출금 금지를 혼동하지 않는다.
7. 확정된 부분 납부 후 남은 청구액만 미납으로 관리한다. 금융 기술 실패/UNKNOWN과 자금 부족은 구분한다. 미확정 납부 중 다음 날 연체 평가가 잘못된 확정 결과를 만들지 않도록 청구별 잠금/보류·직원 검토 경계를 명시하고, 기존 납부기일 다음 날 연체 정책을 임의 변경하지 않는다.

### 기존 승인안에 추가되는 파일·DB2 범위

- 기존 제안 `internal/ledger/CreditFundingController.java`, `CreditFundingService.java`, `CreditFundingApprovalRepository.java`, DTO/보안 허용 목록에 목적 제한 AUTO_INTEREST 명령과 다중 원장 결과를 추가한다. 기존 LedgerService 일반 입출금 경로를 우회하는 별도 단순 INSERT 구현은 금지한다.
- DB2 신규 `credit_interest_debit_mandate`(목적·소유자·계좌·계약·동의/철회 버전·효력·상한·인증 증거), `credit_interest_payment_result`(operation/requestNo UNIQUE, 실제 현금/차입/납부 금액 CHECK, 조건부 입금/출금 원장 FK)를 제안한다. 승인/소비와 결과 저장은 원장 트랜잭션에 참여한다. 일반 출금 권한으로 확대하지 않으며 필요 컬럼/제한된 함수·GRANT만 별도 승인받는다.
- credit의 FinanceJobs/FinanceService, 실제 FINK용 납부 예약·청구 충당·mandate 동의 경계, V022 이후 migration 및 Bank/Booking을 함께 확장해야 한다. 기존 V001~V021과 TEST 원장 동작은 보존한다. 독립 금융 재원과 실제 은행 재원에 같은 함수 이름만 연결하여 성공을 가장하지 않는다.
- 서버1의 실제 고객 사전 약정/철회 API와 고정 자동 납부 중계 경로도 추가 승인 대상이다. 새 경로·mandate 전용 승인 주체·실행/조회 역할을 확정하기 전 코드·DB2를 변경하지 않는다.

### 추가 통합 합격 기준

| 조건 | 실제 은행/credit 양쪽에서 확인할 결과 |
|---|---|
| 현금 충분 | 청구액만 은행 출금, 납부/충당1회, 차입/원금 증가0 |
| 현금 부족·차입 미동의 | 사용 가능한 현금 범위 부분 출금, 차입0, 잔여 미납 및 기일 후 연체 정책 확인 |
| 차입 동의·한도 충분 | 현금 우선+부족분 차입, 은행 별도 입금/출금과 credit 별도 인출/납부 분개, 정확한 원금 증가 |
| 한도 부족/차입 제한 | 허용된 현금·차입 범위까지만 납부. 미납·차입 차단 이유를 구분 |
| 동결/해지/미구성 mandate/철회 | 금지된 출금0·신규 차입0, 기존 승인/인증 실패 코드 유지 |
| 업무 재실행·재시작·응답 유실 | 같은 영속 requestNo·은행 출금1회·충당1회·원격 결과 우선 조회 |
| 은행 성공 후 credit 실패 | 은행 재출금 없이 로컬 분개·청구 상태 복구, UNKNOWN 예약 유지 |
| 일반 상환/다른 자동 납부와 경합 | 같은 이자 이중 충당·초과 출금·가용 한도 오복원 없음 |
| 일별/월별/만기/연장 회귀 | 과거 이자·금리/기간·소수 이월·지연 청구 검토·연장 약정/OTP·만기 차입 제한 보존 |

각 항목은 독립 금융 SQL, Mock 어댑터, 임시 PostgreSQL, 실제 Spring+mTLS+격리 은행 계좌 자동 출금으로 구분해 결과를 보고한다. 현재 이 추가 항목의 실제 은행 자동 납부는 미구현·미검증이다. 기존 테스트 수치로 대체하지 않는다.
