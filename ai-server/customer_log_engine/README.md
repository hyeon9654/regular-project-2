# FINK 고객 로그 검사 모듈

고객 한 명의 거래 요청과 사전에 검증된 비식별 로그를 받아 **입력 유효성, 개별 규칙 근거, 그룹별 신호**를 돌려준다. 거래 정상·사기 확정, 차단, 계좌 정지, 알림 발송과 모델 학습은 하지 않는다. DB·네트워크·기존 서버 의존성이 없다. [서비스 원천 조사와 연계 후보](SOURCE_AUDIT.md)에 코드와 스키마 근거가 있고 [연구 결과](RESULTS.md)에 합성 자료 측정과 남은 결정 사항이 있다.

## 실행

Python 3.11 이상 표준 라이브러리만 필요하다. 저장소 루트에서 아래 명령을 실행한다. Windows에서는 ai-server로 이동한 후 python 대신 `.\.venv\Scripts\python.exe`를 사용할 수 있다.

```sh
cd ai-server
python -B -m customer_log_engine.examples.run_demo
python -B -m customer_log_engine.examples.scenarios
python -B -m customer_log_engine input.json --text
python -B -m unittest discover -s customer_log_engine/tests -t . -v
```

```python
from customer_log_engine import RuleEngine
from customer_log_engine.examples.run_demo import example, NOW

engine = RuleEngine()
payload = example()
report = engine.inspect(payload, now=NOW)
one = engine.inspect(payload, now=NOW, only=["TX01"])
```

명령줄은 JSON 파일 하나를 검사한다. 파일 대신 `-`를 쓰면 표준 입력을 읽는다.

|옵션|의미|
|---|---|
|`--text`|JSON 대신 한국어 설명을 출력한다|
|`--now 2026-01-13T12:00:00+09:00`|재현용 기준 시각|
|`--candidates [파일]`|연구용 후보 규칙도 실행한다|
|`--config 파일`|다른 규칙 설정을 쓴다|

종료 코드는 0이 검사 완료, 2가 입력 거부 또는 실행 오류다. 신호 유무는 종료 코드에 반영하지 않는다. 출력에는 고객의 금액 통계가 있으므로 입력과 같은 수준으로 보호한다.

now는 재현용 신뢰 시계다. 생략하면 실행 시점의 UTC 시계를 쓴다. 입력의 요청 시각을 now로 복사하지 않는다. 로그를 호출자가 직접 넘기는 라이브러리다. 서버 API는 등록하지 않는다.

## 입력 계약

원시 DTO와 테이블 전체를 넘기지 않는다. 다음은 **독립 호출용 파생 계약**이다. 시각은 초 이상 정밀도의 ISO 8601 문자열로 Z 또는 ±HH:MM을 필수로 쓴다. 이름이 같은 회원 ID는 모두 일치해야 한다. 회원·계좌·로그 ID는 양의 signed bigint 범위 정수다. 요청별 현재 주체와 각 과거 계좌 소유 관계는 신뢰된 어댑터에서 먼저 확인해야 한다.

|키|호출자가 공급할 값|
|---|---|
|request|request_no 1~30자, member_id, account_owner_id, account_id, request_type 입금·출금·이체, amount 1~999999999999999999원 정수 또는 18자리 이내 ASCII 숫자열, requested_at. 이체에만 recipient_key 필수. ip_key 선택|
|history|완료된 과거 거래 목록의 관측 구간. 각 행에 request_no, member_id, account_id, request_type, amount, 이체에만 recipient_key, created_at, processed_at, available_at, status 값 완료|
|identity_checks|고객에 연결된 감사 구간. 각 행에 log_id, member_id, created_at, available_at, action 값 얼굴 확인 또는 신분증 확인, success 불리언. 실패 시에만 error_code 필수|
|accesses|해당 고객의 과거 요청 구간. 각 행에 log_id, member_id, created_at, available_at, ip_key|
|credential|회원별 현시점 스냅숏과 failed_count. 성공 후 초기화될 수 있는 연속 누계|
|registration|스냅숏과 최초 등록 행의 created_at. 기기 UUID를 전달하지 않는다.|
|jwt|스냅숏과 verified=true, issued_at, expires_at. 고객 역할과 주체 및 서명을 기존 인증 계층에서 확인한 파생 사실만 받는다. 만료 시각은 발급 시 알려진 값이다.|

- request만 필수다. 미수집 원천은 키를 생략한다. 명시적 null, NaN, 무한대, bool 금액, 알 수 없는 필드와 정답 라벨은 거부한다. 이 모듈은 원시 로그인 요청, PIN·OTP·JWT, 실제 계좌번호나 IP를 받지 않는다. 수취인 키는 cp_ 뒤, 접속 키는 ip_ 뒤에 각각 소문자 16진수 16~64자다. 동일 고객의 일관된 가명 매핑을 어댑터가 제공해야 한다.
- 세 관측 구간은 각각 member_id, since, as_of, complete, trusted, events로 구성한다. 스냅숏은 member_id, as_of, trusted를 공통으로 가진다. trusted는 상류 검증 결과이며 외부 요청자가 스스로 선언할 수 있는 값으로 사용하면 안 된다. complete는 명시적인 관측 범위 안의 누락 여부다. 완전성을 보증할 수 없으면 false로 보낸다. 가용 시각을 확인할 수 없는 원천은 생략한다.
- created_at ≤ processed_at ≤ available_at ≤ as_of ≤ t0를 검사한다. 거래·처리 발생은 t0 미만만 사용한다. available_at과 t0가 같으면 발생 순서가 확인된 과거 건만 허용한다. 같은 시각에 발생했거나 처리된 행은 과거 집계에서 제외한다. 미래 시각, 중복, 현재 요청번호, 소유자 불일치, 불신 출처, 오래된 스냅숏은 입력 검증에서 중단한다. 현재 거래의 상태값은 금지한다. 수취인 정보가 없는 입출금에는 관계 규칙을 적용하지 않는다.
- 기본 관측 창은 최대 90일이다. 회원별 완료 이력을 계좌에 걸쳐 집계한다. 관측 30일 및 10건 이상과 complete=true를 개인 기준으로 삼는다. 최근 7일과 이전 기간을 분리한다. 관측 범위 밖의 최초 거래 여부는 알 수 없다. NO_HISTORY는 이력 0건이고 SPARSE는 표본 부족이다. 신규 가입 여부를 단정하지 않는다. 짧은 구간을 완전히 관측했다면 장기 이력이 적어도 단시간 반복은 검사할 수 있다.
- as_of가 최대 120초 전인 자료까지 허용한다. 이후의 미관측 공백과 사용한 건수는 sources에서 확인한다. 소스당 최대 50,000행이다. 일부만 전달할 때 complete=true로 표시하면 안 된다. IP가 프록시 주소인지 고객 주소인지 확인할 수 없으면 해당 키를 보내지 않는다.

## 결과 읽기

validation.FAIL은 첫 입력 오류의 위치와 사유를 알린다. 이때와 처리 오류 때는 규칙을 실행하지 않는다. validation.PASS는 형식과 시점 검사 통과를 뜻한다. profile은 금액 평균·중앙값·모표준편차·MAD, 일평균 거래 수, 한국 시각별 빈도, 수취 계좌 수·현재 관계 통계, 최근·과거 기준선을 제공한다. 입력이나 결과를 자동으로 출력·저장하지 않는다. 개인별 집계도 접근이 제한된 정보로 취급한다.

각 rules 항목의 PASS는 해당 신호 미발생, FAIL은 해당 신호 발생, UNKNOWN은 표본·관측 부족, NOT_AVAILABLE은 미수집·구조적 비해당, ERROR는 격리된 규칙 예외다. 정상 거래라는 종합 판정은 없다. data_available은 판정할 근거가 충분할 때만 참이다. 비활성 규칙은 disabled에 남는다. signal이 참인 경우에만 실험 설정의 INFO·LOW·MEDIUM·HIGH·CRITICAL을 적용하고 그 외는 INFO다. signals에서 동일 그룹은 최대 위험 수준 한 건과 원인 규칙 목록으로 묶는다. 그룹 간 확률이나 가중치를 산출하지 않는다.

추가 항목은 다음과 같다. 모두 규칙 판정을 바꾸지 않는다.

|항목|내용|
|---|---|
|`rules[].evidence`|관측값, 기준값, 단위, 고객의 평소 값, 비교 방향. 판정하지 못했으면 null|
|`combination`|서로 다른 신호 그룹 수, MEDIUM 이상 그룹 수, 가장 높은 수준, 함께 나타난 조합 이름|
|`quality`|누락·조회 공백·중복 의심 경고, 판정한 규칙 수, 판정하지 못한 이유별 규칙|
|`candidates`|후보 규칙 결과. 켜지 않으면 null이며 `signals`에 섞이지 않는다|
|`profile`|분위수·최대값, 현재 금액의 위치, 24시간 누적 출금·이체, 거래 간격, 계좌별 사용|

`explain.explain(report)`와 `explain.to_text(report)`가 같은 결과를 한국어로 풀어 준다.

## 실험용 규칙 기준

[experimental.json](experimental.json)의 enabled, level, params를 변경한 **별도 파일**을 RuleEngine(config_path=...)으로 전달할 수 있다. 운영 검증 설정은 없으며 experimental 이외의 단계나 잘못된 구성은 거부한다. 아래 값은 기존 모델 또는 실제 운영 임계값과 무관하다.

|ID|발생 조건|수준·그룹|
|---|---|---|
|AUTH01|30분간 FACE_NOT_SAME 또는 NOT_SAME_PERSON 3회 이상. 기술 오류 제외|MEDIUM · identity|
|AUTH02|PIN 연속 실패 스냅숏 3 이상|MEDIUM · credential|
|SES01|검증된 유효 토큰 발급 후 60초 이내|LOW · session|
|SES02|만료 시각 ≤ 요청 시각. 기존 인증 판정을 대체하지 않음|HIGH · session|
|DEV01|등록 후 24시간 이내|LOW · device|
|NET01|10분간 현재 주소를 포함한 인접 접속 키 변화 2회 이상. 서로 다른 주소의 동시 사건은 보류|MEDIUM · network|
|TX01|같은 유형 5건 이상에서 현재액 ≥ max(중앙값×4, 중앙값+6×MAD)|MEDIUM · amount|
|TX02|직전 1시간에 현재 요청을 합해 5건 이상이며 이전 기간의 시간당 빈도 5배 이상|MEDIUM · velocity|
|TX03|5분간 현재 요청 포함 4건 이상|MEDIUM · velocity|
|TX04|10분간 현재 이체 포함 동일액 이체 3건 이상|MEDIUM · velocity|
|TX05|현재 KST 시각의 전·해당·다음 시간대 비중 합계 5% 이하. 자정 순환 적용|LOW · clock|
|TX06|과거 이체 상대 1개 이상이고 현재 상대는 관측 기간 처음|LOW · relationship|
|TX07|현재 상대와 4건 이상이고 이번 금액이 관계 중앙값 3배 이상|MEDIUM · amount|
|TX08|10분간 현재 이체 포함 고유 수취 계좌 4개 이상|HIGH · velocity|
|TX09|최근 완료 7일 4건 이상, 이전 8건 이상에서 최근 중앙값이 이전의 3배 이상|MEDIUM · amount|

AUTH03 회원별 로그인 실패, AUTH04 인증수단 변경, SES03 실제 로그인 직후, DEV02 신규 기기 접속, DEV03 환경 변화는 연결된 이력 근거가 부족해 NOT_AVAILABLE을 반환한다. 가입 시각, 현재 실패 누계, IP 변화처럼 의미가 다른 값으로 대체하지 않는다.

### 연구용 후보 규칙

[candidate_rules.json](candidate_rules.json)에 따로 둔다. **승인된 기준이 아니며 기본값은 꺼짐이다.** `RuleEngine(candidate_path=CANDIDATE)` 또는 `--candidates`로 명시할 때만 실행한다. Shadow 작업자는 사용하지 않는다.

|ID|발생 조건|수준·그룹|
|---|---|---|
|CD01|같은 유형 10건 이상에서 현재액 ≥ 과거 최대액×1.5|MEDIUM · amount|
|CD02|24시간 출금·이체 합계 ≥ 이전 24시간 구간 최대 합계×3. 활동 구간 5개 이상|MEDIUM · amount|
|CD03|1시간 동안 같은 수취인에게 3건 이상. 금액 무관|LOW · velocity|
|CD04|마지막 거래 후 14일 이상이면서 평소 간격 중앙값×5 이상|LOW · clock|
|CD05|처음 보는 수취인에게 평소 이체 90백분위×2 이상|MEDIUM · relationship|
|CD06|1시간 내 입금액의 80% 이상을 이후 출금·이체|LOW · flow|
|CD07|30분 동안 본인 계좌 3개 이상에서 출금·이체|MEDIUM · velocity|
|CD08|관측 기간에 쓰지 않은 본인 계좌에서 거래|LOW · account|

## 모델과 분리한 비교

- `decision_interface.inspect_with_ai(engine, payload, prediction, now=...)`는 검증된 요청과 동일한 requestNo의 기존 evaluated 응답에 대해 riskScore 범위, threshold, 모델명·버전, isAnomaly 일관성을 점검한다. 결합 결과의 ai와 engine을 개별 보존한다. 민감한 결합 키는 응답에서 제외한다. 입력 검증 실패 시 결합하지 않으며 AI 출력 불일치는 ValueError다.
- `evaluation.evaluate(pairs, target_recall=0.90)`는 사후 검증 전용이다. pairs의 각 행에 유일한 비식별 id, 확정 이진 y, 원본 ml 확률, 외부에서 별도 승인된 candidate 점수, 같은 거래의 engine 결과를 제공한다. 키 정렬과 동일 모집단 여부는 제공자가 사전에 대조한다. 미확정·누락 점수·규칙 예외를 자동 삭제하지 않고 평가를 중단한다. 목표 재현율을 만족하는 최대 임계값을 각 점수의 양성 순위에서 구하며 동률은 포함한다. 실제 재현율이 다르면 오탐 감소량을 비워 둔다. 지표·혼동행렬, 규칙별 신호와 정상 오탐, 프로필별 상태, 처리 시간을 집계한다. 운영 임계값을 선정하거나 새 결합 점수를 만들지 않는다.
- `research_evaluation.compare(rows, repeats=300, seed=0)`는 V2 단독, 엔진 단독, 둘의 결합을 같은 표본에서 비교한다. 각 행은 id, customer, y, report이고 v2 경보 여부와 하위집단 이름을 더할 수 있다. 하위집단·규칙별 결과와 고객 단위 부트스트랩 구간을 돌려준다. 검증 실패나 규칙 오류가 있으면 해당 행을 빼지 않고 중단한다.

## 정책 연구

`policy_study`는 규칙과 정책을 합성 자료에서 비교하는 연구 코드다. Shadow 작업자는 사용하지 않는다. `policies.classify(fired, v2_alert, policy)`는 같은 원인의 규칙을 하나로 세어 거래를 V2 경보, CRITICAL 후보, 추가 확인 대상, 참고 기록으로 나눈다. 모두 기록용 분류이며 거래를 막지 않는다. 설정은 [research_policy.json](policy_study/research_policy.json)에 있다.

최종 결론은 V2를 유지하고 엔진은 기록에만 쓰는 것이다. 한때 추천한 시간대 규칙(TX05)은 독립 자료에서 다시 확인한 뒤 철회했다. 근거와 한계는 [연구 결과](RESULTS.md)에, 발표 자료는 [presentation](presentation/README.md)에 있다.

## 개인화 모델 연구

`personal_study`는 엔진 프로필에서 만든 연속형 피처 20개를 LightGBM에 넣어 비교한다. `features.behaviour(inputs, profile)`는 학습과 추론에서 같은 계산을 쓴다. 모델 파일은 저장하지 않으며 서버와 Shadow 작업자는 이 코드를 쓰지 않는다. 엔진 본체와 달리 numpy, pandas, lightgbm이 필요하다.

## 검증과 한계

Windows Python 3.12.10에서 가상 입력 테스트 116건이 통과했다. 여기에는 필드를 무작위로 훼손한 입력 3,000건이 예외 없이 처리되는지 보는 검사가 있다. 단일 프로세스에서 가상 완료 이력 30건·1,000건·2,000건을 각각 500회·100회·100회 검사했다. inspect 내부 처리의 중앙값과 95백분위는 0.79·1.65ms, 22.6·35.0ms, 43.3·69.7ms였다. DB·통신·모델·직렬화 및 동시 부하를 포함하지 않는다. 승인된 실거래 라벨은 사용하지 않았다. 합성 자료의 비교 결과는 연구 결과 문서에 있다. 실제 고객의 탐지율이나 오탐 개선은 미검증이다.

## 파일 구성

- 진입·계약·설정 — __init__.py, __main__.py, schemas.py, config.py, strict_json.py, experimental.json, candidate_rules.json
- 검증·시점 필터·프로필 — validators.py, log_filter.py, customer_profile.py
- 검사 — rule_engine.py, combination.py, quality.py, rules/__init__.py, rules/common.py, rules/authentication.py, rules/transactions.py, rules/candidates.py
- 설명·결합·평가 — explain.py, decision_interface.py, evaluation.py, research_evaluation.py
- 예제 — examples/__init__.py, examples/run_demo.py, examples/scenarios.py, examples/replay_v8.py, examples/slide_cases.py
- 가상 검증 — tests/__init__.py, tests/support.py, tests/test_validators.py, tests/test_behavior.py, tests/test_access.py, tests/test_engine.py, tests/test_evidence.py, tests/test_candidates.py, tests/test_research_evaluation.py
- 정책 연구 — policy_study/PROTOCOL.md, research_policy.json, policies.py, measure.py, study.py, cases.py, charts.py, EARLIER_RESULTS.md, tests/test_policy_study.py
- 편향 검증 — policy_study/FINAL_VALIDATION_PLAN.md, bias.py, worlds.json, worlds.py, measure_worlds.py, evaluate_worlds.py, final_charts.py, build_package.py, tests/test_worlds.py, tests/test_slide_material.py
- 개인화 연구 — personal_study/PROTOCOL.md, plan.json, features.py, train.py, final.py, tests/test_personal_study.py
- 문서 — README.md, RESULTS.md, RESEARCH_RECORD.md, results, presentation, SOURCE_AUDIT.md
