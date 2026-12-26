# 테스트 계획과 실행 경계

실제 결과는 [PROGRESS.md](PROGRESS.md)에 기록한다. 실제 기존 DB·Redis·금융 API·SMS는 어떤 테스트에서도 사용하지 않는다.

## PHASE 02 외부 연결 없는 검증

| ID | 시나리오 | 검증 방법 |
|---|---|---|
| E01 | 기존 tracked 파일 무변경 | git diff 및 staged diff, HEAD·브랜치 확인 |
| E02 | PHASE 01 문서 보존 | 이동 직전/직후 4개 SHA256 동일 확인, 이후 수정은 신규 디렉터리에서만 |
| E03 | 신규 경계 | untracked 파일이 credit-extension에만 존재, 비밀·venv·캐시 제외 |
| E04 | Java 빌드 | 전용 Gradle user home, test·bootJar, jar 리소스 검사 |
| E05 | 기본 기동 무접속 | OfflineApplicationTest: DataSource·RedisConnectionFactory·Flyway bean 없음 |
| E06 | Clock | UTC 15:01이 서울 다음 날 날짜로 Health에 반영 |
| E07 | Health와 준비 상태 | 200 UP, 기본 readiness=503 NOT_CONFIGURED |
| E08 | 비공개 업무 경로 | 미인증 GET 금융 경로 401 UNAUTHORIZED 확인. 설정상 인증 후 권한 거부는 403 FORBIDDEN이며 해당 통합 검증은 미완료 |
| E09 | DB 대상 차단 | 기존 DB명·역할·원격·localhost alias·쿼리 옵션·다중 호스트 거부. 실연결 없음 |
| E10 | Redis 대상 차단 | 기존/잘못된 포트·원격·DB 번호 공유 거부. 실연결 없음 |
| E11 | Flyway 승인·표식 | 승인 없으면 Runner 생성 거부, 가짜 JdbcTemplate로 DB/사용자/marker 불일치 거부 |
| E12 | 민감 오류 | 예외의 내부 연결 정보가 응답에 포함되지 않음 |
| E13 | Python | 독립 venv·pip check, 인프로세스 Health·예측 미구현 404 |
| E14 | 포트 | OS 수신 목록만 조회, 18080/15432/16380/18000/15173/14000 충돌 확인 |
| E15 | 문서·배포물 | 로컬 링크·정책 항목·코드 fence, jar에 provisioning/fixture/비밀 파일 제외 |

단위 테스트의 가짜 JDBC 응답은 실제 PostgreSQL 연결 성공·SQL 실행 성공을 의미하지 않는다. 기본 readiness 503을 DB 실패나 환경 구축 완료로 혼동하지 않는다.

## 신규 DB 승인 후 검증 — PostgreSQL 실행 완료, Redis 대기

- 독립 클러스터 PID·포트·데이터 디렉터리·DB·역할·marker·권한 대조.
- app 역할의 DDL·marker 변경 거부, migrator의 전용 Schema 범위 확인.
- V001/V002 적용·재기동 no-op·checksum·Flyway history 확인. clean·baseline 자동 실행 금지.
- 불균형·한 줄·0원·양방향·다른 통화·존재하지 않는 FK·같은 operation leg 중복 거부.
- POSTED header/line 수정·삭제·추가 거부, DRAFT 편집과 POSTED 전환의 동시 경합.
- 트랜잭션 중간 실패의 전체 rollback, fixture를 별도 요청 없이 실행하지 않음.
- 신규 Redis가 실제 별도 프로세스·디렉터리인지 확인 후 연결·PING 검증.

PostgreSQL 고유 제약·트리거는 H2로 대체 검증했다고 주장하지 않는다. 승인 전 Testcontainers·임시 PostgreSQL·Docker로 DB를 만드는 방식도 사용하지 않는다.

## PHASE 03 금융 시나리오 — 미구현

| 영역 | 기대 검증 |
|---|---|
| 신청·승인 | 50만/3000만 경계, 10만 신청 단위, 동시 활성 계약 1개, 직원 최종 승인 |
| 자격 | 실제 동결·미해결 소명·조회 실패 차단, Shadow 점수로 차단하지 않음 |
| 차입·상환 | 한도 경합·부분 상환·재인출, 멱등키 같고 조건 다르면 거부 |
| 납부 | 현금 우선·남은 한도 부분 납부, 인출/납부 두 원장 한 commit, 실패 전체 rollback |
| 제한 | FDS·소명·연체·만기 때 이자용 인출도 거부, 현금 상환은 기존 동결 제한 준수 |
| 충당 | 연체이자→미납 일반이자→원금, 원금 지정 의도와 실제 배분·원금 전용 충돌 |
| 금리 | 정상 12%·연체 15% 상한, 약정+3%p, 과거 이자 소급 금지, 동일 기간 중복 부과 금지 |
| 날짜 | 달력일, 서울 자정 경계, 기일 다음 날 연체, 만기일 인출 금지·다음 날 만기 원금 연체금리 |
| 정밀도 | scale 12, 365/366, 원 미만 청구 절사와 이월, 최종 종료 시 소수 잔여 절사 |
| 연체 | 계약 중 미납 이자 별도 채무, 그 이자 자체에 연체이자 없음, 매일 현금 재시도 |
| 만기 | 30/7/1일 안내, 직원 재심사 1년 연장, 원금 0과 계약 해지 구분 |
| AI | t 이전 특징, 실제 미래 납부·연체 상태 정답, 30일 관찰·검열·분할 누수 검사 |

자동 납부·재시도 09:00, 내부 소수점 12자리·HALF_EVEN, 원금 전용 요청의 우선 미납 충돌 거부는 확정 정책이다. 최초/최종 청구·장애로 인한 청구 지연·시간 경계·최종 재시도 종료 조건 등 남은 항목은 승인 전 임의로 정하지 않는다.


## 실제 실행 결과와 추가 금융 검증 계획

Java 17 빌드·단위/컨텍스트 테스트 25건, 신규 PostgreSQL 18.1 제약·권한·동시성 테스트 33건, 임시 Python 3.15 API 테스트 2건이 통과했다. Python 3.12 실행과 Redis 실연결은 미검증이다. PHASE 02-FIX는 문서만 보완하므로 빌드·DB 테스트·HTTP Health를 반복하지 않는다.

## PHASE 03-01 추가 검증

| 영역 | 실제 검증 |
|---|---|
| Java 도메인 | 최소/최대·단위·분수 원화·음수/초과 원금·가용 한도·금리·납부일·날짜·상태 전이·미확인 제한·서울 만기 경계 |
| Java 저장 안전성 | 트랜잭션 없는 행 잠금/저장 요청을 JDBC 접근 전 차단. 기본 컨텍스트에 Repository/Service도 없음 |
| Java 실제 PostgreSQL | JDBC hydration·구조적 전이 저장·version 충돌·서비스 workflow 우회 거부·전체 fixture rollback 4건 |
| PostgreSQL 신규 44건 | 한도·원금·금리·납부일·NOT NULL·PK/FK/UNIQUE·윤일/월말·상태 전이·불변조건·원장 잔액 대조·기장 차단·권한·롤백·동시 ACTIVE 생성·동시 CAS |
| 기존 PostgreSQL 33건 | 기존 원장 제약·확정 불변성·양방향 잠금 경합·REPEATABLE READ·잘못된 Java Flyway 대상 차단 회귀 |
| Flyway | V003 최초 성공, 재실행 시 이력 001/002/003 유지 |
| 기존 데이터 | 시작 시 원장 계정 18·journal 9·line 20의 PK별 값 해시가 종료 후에도 동일 |

기존 test_server_identity_and_flyway_history는 새 버전 추가에 맞춰 현재 migration 파일 목록과 성공 이력을 대조하도록 바꿨다. V001/V002 테스트를 삭제하거나 실패를 무시하지 않았다. 수집 경로 오류 1회를 수정해 database 작업 경로에서 실행했고 PostgreSQL은 총 77건 통과했다.

DB 테스트 fixture는 UUID로 분리한다. Java 4건과 Python 대부분은 롤백한다. 동시성 테스트가 실제 commit한 새 합성 자료 및 기존 회귀 테스트의 새 원장 증거는 보존하고 기존 자료를 정리 명목으로 삭제하지 않는다. SQL 전이 저장은 테스트에서만 실행하며 실제 신청·심사·약정·해지·인출 테스트 완료를 의미하지 않는다.

최종 실행은 Java 46건(기존 25 + 신규 단위/저장 안전성 17 + 실제 DB 4)과 PostgreSQL 77건 모두 실패/오류/skip 0이다. 최신 bootJar 생성도 성공했다. Python AI API 테스트·Redis·외부 HTTP smoke는 이번 변경 대상이 아니어서 반복하지 않았다.

추가 금융 검증은 청구 구간 [P,D)의 P 포함·D 제외, D일 발생분의 다음 청구 배정, 00:05 발생 완료 후 00:10 확정 제안, 09:00 부분 납부, 미납 익일 연체, 스케줄러 누락 복구, 원금 전용/일반 상환 동의, 수동 상환·자동 납부 경합을 다룬다. [청구·스케줄러 상세 설계](BILLING_AND_SCHEDULING.md)의 확정 정책과 제안 경계를 구분하고 PHASE 03 승인 후 검증한다.
