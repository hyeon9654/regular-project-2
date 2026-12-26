# FINK 고객 로그 원천 조사

2026-12-24 기준 Git HEAD `19e860955916ead530c4711febe38a338c3aba38`의 코드와 DDL을 읽었다. DB 접속, 고객 원문 열람, 운영 로그 조회, 학습 및 테스트셋 평가는 수행하지 않았다. 아래의 수집은 저장 코드가 확인됐다는 의미다. 실제 적재율, 권한, 운영 환경의 빈 등록과 시간 정확도는 확인되지 않았다.

## 경로

표에서 E는 `external-server/src/main/java/external/`, D1은 `external-server/src/main/resources/db/init2.sql`, D2는 `internal-server/src/main/resources/db/init.sql`을 뜻한다. 경로 뒤 숫자는 이 기준 버전의 줄 번호다. DDL에 들어 있는 시드 생성 규칙과 모의 탐지 API는 고객 행동 근거에서 제외했다.

- `front/member-app`은 Flutter 고객 앱이고 `front/staff-web`은 직원용 웹이다. `front/member-app/lib/api/transfer_request.dart` 7–56에 요청 계약이 있다. `transfer_api.dart` 19–37의 send는 실거래 조건에서 조회 전용 예외를 내며 예시 거래는 Sample로 처리한다. 앱 전체 쓰기 경로 활성 여부는 별도 점검이 필요하다.
- 외부 Spring 서버는 고객 인증, 계좌·거래 조회, FDS 작업 요청과 사건·알림 처리를 담당한다. 내부 Spring 서버는 회원과 원장 계좌의 원천 시스템이다. `ai-server`는 FastAPI와 작업 소비자를, `infra`는 인프라 구성을, `research`는 별도 연구 산출물을 담고 있다. 신규 패키지는 이들과 별개이며 표준 라이브러리만 사용한다.

## 수집 상태

①은 수집·조회 구현 확인, ②는 DB에 정의되어 있으나 기존 AI 작업 본문에 직접 전달되지 않음, ③은 조사한 경로에 수집 구현 없음, ④는 연결·시점 추가 확인 필요를 뜻한다. 저장과 전달은 동시에 해당할 수 있다.

|분류|데이터와 실제 근거|거래 시점 활용 조건|
|---|---|---|
|①②|D2 49–86 member.member_id, profile.member_id·version, account.account_id·member_id. D1 55–58 account 사본. E/transfer/TransferController.java 114–134 및 TransferRepository.java 49–64|JWT 고객과 소유 계좌 조인으로 검증한다. 성명, 전화번호, 생년월일, PIN은 필요 없다. 이력은 같은 회원의 소유 계좌만 허용한다.|
|①④|E/transfer/dto/TransferCreateRequest.java 19–36, TransferEntity.java 111–135, TransferService.java 30–52|거래번호·계좌 ID·유형·금액·이체 상대가 요청에 있다. 신청자와 소유자를 별도 검증한다. 최초 접수 시계는 연계 시 지정·고정해야 한다.|
|②④|D1 74–87 transfer.request_no·account_id·request_type·amount·status·to_account_no·created_at·processed_at. E/transfer/TransferJournal.java 38–54, 115–122, 166 부근|시점 전 완료와 조회 가능성이 확인된 건만 사용한다. 입출금은 상대 없음. 상대 계좌는 동일성이 유지되는 비식별 키로 변환한다. 과거 거래 이력은 별도로 등록한 수취인 명부와 다르다.|
|②④|D1 59–73 ledger 및 restriction, D2 91–116 ledger. E/transfer/TransferRepository.java 21–24, 73 이후|원장의 occurred_at과 사본 created_at은 구분한다. 이번 규칙은 transfer 완료 이력을 사용하며 원장 양쪽 행을 중복 집계하지 않는다. 현재 거래의 결과·사후 잔액·동결 상태는 입력에서 제외했다.|
|①②|D1 1447–1452 credential.failed_count·locked. E/auth/PinCheckService.java 18–35, CredentialEntity.java 27–51|실패 누적과 성공 시 리셋이 있다. 해당 고객의 신뢰 가능한 시점 스냅숏만 AUTH02에 쓴다. 고객별 실패 시각 목록이나 최근 실패율은 복원할 수 없다.|
|①②|D1 1455–1460 device.member_id·device_uuid·created_at. E/auth/SignupSaver.java 18–23, CustomerAuthService.java 24–32, E/transfer/dto/TransferCreateRequest.java 19–36|회원당 한 등록 행이며 가입에서 저장하고 로그인 시 찾는다. DEV01은 등록 시각만 쓴다. 현재 거래 단말과의 결속이나 변경 이력은 확인되지 않았다.|
|①④|E/security/TokenService.java 26–41, SecurityConfig.java 48, 58–76, 101–109. E/auth/CustomerAuthController.java 18–26|고객 JWT subject·role·iat·exp가 있다. 무상태 경로다. 승인된 서버가 기존 인증 처리에서 검증하고 고객에게 결속한 발급·만료 시각만 전달할 수 있다. 로그인 원문·토큰·세션 ID는 받지 않는다.|
|①②④|D1 1479–1490 request_log.log_id·member_id·source_ip·path·status_code·created_at. E/common/log/RequestLogFilter.java 22–54, RequestInfo.java 15–21, LoginPerson.java 11–29|현재 요청 주소는 getRemoteAddr와 MDC에 있고 요청 로그는 체인 종료 후 기록한다. 현재 요청의 응답 상태는 사용할 수 없다. 프록시 주소와 실제 접속자 구분, 회원 연결 및 저장 누락을 검증한 경우에만 과거 주소와 비교한다.|
|①②|D1 1463–1476 audit. E/common/audit/AuditAspect.java 30–79, AuditLogService.java 15–17, E/idcard/FaceService.java 30–43, IdCardService.java 57–64|고객 지정이 확인되는 얼굴 확인·신분증 확인 실패 중 FACE_NOT_SAME, NOT_SAME_PERSON만 센다. 요청 로그와 중복 합산하지 않는다. 기술 오류와 횟수 제한은 불일치로 계산하지 않는다.|
|①④|E/otp/OtpService.java 22–62, OtpStore.java 12–32|가입용 Redis 상태다. 현재 거래 회원의 인증 실패 이력과 연결할 수 있다는 근거가 없어 제외했다.|
|③|D1 1447–1490, E/security/SecurityConfig.java 48·101–109, E/auth/CustomerAuthService.java 24–32, E/common/log/LoginPerson.java 11–29, E/transfer/dto/TransferCreateRequest.java 19–36|로그인 경로에서 bearer 검증을 건너뛴다. 로그인 성공·실패를 회원별로 보존하는 시계열, 인증수단 교체 이력, 현재 거래 기기 ID·환경 지문·이동/위치 이력, 별도 수취인 등록 이력과 앱 클릭·화면 체류 행동은 해당 경로에서 확인되지 않았다. 빈 회원 ID를 IP로 복구하지 않는다.|
|④|E/common/entity/BaseTime.java 12–19, E/ExternalApplication.java 8, D1 74–86·1463–1490|created_at은 생성 시각이다. 최초 HTTP 접수·커밋·복제 가시 시각의 일치를 증명하지 못한다. since, as_of, available_at, trusted, complete, 비식별 키는 독립 호출 어댑터 계약이다. DB 칼럼으로 가정하지 않는다.|

## 기존 FDS 경로

1. E/transfer/TransferController.java 42–45 → TransferService.java 30–52 → TransferExecution.java 26–29, 47–54 → TransferJournal.java 38–54로 연결하는 코드가 있다. 실행 객체가 없는 경우 TransferService가 오류를 반환한다. 조사한 main 소스에서 TransferExecution의 빈 생성과 TransferJournal이 참조하는 transfer_intent의 D1 생성문을 확인하지 못했다. 현재 운영의 쓰기 가능 여부는 UNKNOWN이다.
2. E/transfer/FdsClient.java 21, 36–93과 E/ai/AiJobs.java 18–28, 58–67에서 Redis fds 작업으로 requestNo, amount만 제출한다. `ai-server/job_worker.py` 154–167과 `ai-server/controller.py` 13–24, 38–43 모두 FdsService.predict로 이어진다. Spring이 항상 HTTP /predict를 직접 부른다고 간주하지 않는다.
3. `ai-server/service.py` 20–38, 47–87, 97–140에서 처리중 요청, 동일 계좌 최근 3개월과 그 이전 1건을 읽고 legacy와 features를 조합해 LightGBM 점수와 설정 임계값을 비교한다. `ai-server/fds/features.py` 63–74는 계좌별 처리 시각을 참조한다. `ai-server/fds-demo.model.json` 2–6의 예시 후보는 tuned_6다. 실제 실행값은 환경 설정과 매니페스트에 의존한다.
4. FdsClient가 점수·임계값과 판정의 일치를 확인한다. 탐지 예외는 TransferExecution을 거쳐 TransferJournal.java 101–123의 거절·사건 생성 코드로 이어진다. E/incident/IncidentService.java 36–66은 모델 사건을 저위험으로 등록하고 중복 사건을 확인한 뒤 E/notification/NotificationService.java 23–30을 통해 알림을 저장한다. D1 88–94와 857–864에 해당 표가 있다. 신규 모듈은 이 경로를 호출하지 않는다.

## 향후 연계 후보와 경계

승인 후에만 검토한다. E/transfer/TransferController.java·TransferService.java에서 최초 t0, 기존 인증 결과의 신뢰된 파생값과 소유 관계를 확보하는 방안을 검토한다. TransferRepository.java와 별도 읽기 어댑터가 회원 범위·가용 시각·키 가명화·조회 완전성을 책임져야 한다. 기존 FdsClient.java·TransferExecution.java의 승인 경로와 분리된 관찰 모드에서 동일 요청번호의 결과만 비교한다. AI 서버 내 연계가 필요하면 `ai-server/job_worker.py` 또는 `ai-server/service.py`가 후보이나 현재 DTO로는 로그를 전달할 수 없다. 별도 계약과 권한 검토가 필요하다. 기존 인증·원장 처리·모델 임계값·차단·알림 동작은 바꾸지 않는다.
