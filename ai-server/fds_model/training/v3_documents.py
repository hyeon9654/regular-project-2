"""Published-source notes and reports populated from the completed research run."""
import json
from pathlib import Path

import pandas as pd

from fds_model.personal import GROUPS


INDUSTRY = """# 금융권 공개 FDS 기술 조사

2026-12-11 열람. A는 현재 적용, B는 기존 이력 파생 후 적용, C는 추가 데이터/시스템 필요,
D는 별도 장기 연구다. 다음 적용 방식과 비용은 FINK의 판단이다.

| 출처 | 공개 일자 | 공개 내용 | FINK 적용 | 데이터 | 난이도 | 한계 |
| --- | --- | --- | --- | --- | --- | --- |
| [토스페이먼츠 FDS 용어집](https://docs.tosspayments.com/resources/glossary/fds) | 본문 날짜 미표기 | 거래의 이상 패턴 탐지와 피해 방지 개념 | B. 계좌별 빈도·금액 프로파일 실험 | 요청 시각·유형·금액 | 중 | 결제 환경과 은행 원장 차이 |
| [토스피드 FDS의 진화](https://toss.im/tossfeed/article/fraud_detection_toss) | 2021-08-10 | 유형별 부정거래 탐지와 대응팀 협업 사례 | C. 모델 결과와 검토 확정 결과 연결 | 직원 검토·고객 소명 | 중 | 사례의 내부 모델, 임계값 비공개 |
| [토스뱅크 TMC 세션](https://toss.im/tmc-25/sessions/engineering/server-46) | 2025 행사, 해당 세션 상세 날짜 미확인 | 기존 탐지 시스템의 구조와 개선 과정을 소개 | C. 피처 조회·추론·업무 결정 단계별 지연 계측 | 요청 추적과 서빙 로그 | 중 | 소개 페이지에서 세부 알고리즘 확인 불가 |
| [토스뱅크 금융사고 대응](https://www.tossbank.com/articles/tossbank-security) | 본문 날짜 확인 불가 | 이상거래 예방과 피해 접수·보상 안내 | C. 탐지와 피해 확인 업무 연결 | 사고·소명·처리 이력 | 중 | 소비자 안내 자료 |
| [카카오뱅크 시퀀스 FDS](https://tech.kakaobank.com/posts/2606-sequence-based-fds-model/) | 2026-06-09 | 앱 행동·거래의 연속 데이터, 변형 ViT, 실시간 서빙과 XAI | B. 거래 간격·유형 변화와 시퀀스 자료 개발. C. 앱 이벤트. D. 모델 구조 연구 | 과거 거래, 앱 시퀀스는 추가 확보 | 중~상 | FINK에는 앱 이벤트와 실제 사기 라벨이 없음. 공개 사례 지연을 FINK SLO로 전용할 수 없음 |
| [케이뱅크 대응 체계](https://www.kbanknow.com/web/customer/financial-fraud/response-system) | 본문 날짜 미표기 | 24시간 FDS와 이상 계좌 모니터링 시스템을 소개 | C. 입력·점수·검토부하 관측 설계 | 시계열 서비스 지표와 확인 라벨 | 중 | 상세 알고리즘 미공개 |
| [KB금융 지속가능경영 보고서](https://www.kbinsure.co.kr/images/co_intrd/esg_mng/pdf/2024_genalVw.pdf#page=74) | 2024 보고 대상 연도, PDF 발행일 미확인 | KB국민은행 AI 보이스피싱 모니터링 운영 | C. 채널·피드백 검토 | 운영 로그 및 확정 결과 | 상 | 데이터 및 모델 미공개 |
| [금융위 신한 계열 의심거래 공유 지정](https://www.fsc.go.kr/no010101/85308) | 2025-09-17 회의 | 신한은행 등 지정 계열사의 의심거래 정보 공유 | C. 기관 연계는 별도 법적·업무 검토 | 외부 의심거래 정보와 접근 통제 | 상 | FINK 적용 권한이나 모델 근거를 제공하지 않음 |
| [금융보안원·금융감독원 공동 FDS 가이드라인](https://www.fsec.or.kr/bbs/detail?bbsNo=11355&menuNo=69) | 2023-10-05 발표 | 공동 탐지룰 운영과 피드백 반영 | A. 기존 룰 자체 성능과 ML 결합 비교 | 기존 룰과 가용 이력 | 중 | 사례 룰을 FINK 운영 기준으로 채택한 상태가 아님 |
| [금융보안원 인터넷은행 공동모델](https://www.fsec.or.kr/bbs/detail?bbsNo=11982&menuNo=69) | 2026-06-24 | 인터넷은행 공동 모델과 자사 FDS 병행, 연합학습 연구 | D. 공동학습은 별도 파트너·거버넌스 필요 | 다기관 데이터·라벨 | 상 | 승인·동질성·거버넌스 비용 |
| [금융위·금감원·금보원 금융권 협의회](https://www.fsc.go.kr/no010101/86997) | 2026-05-28 | 신종 피싱 및 대포계좌 공동 탐지룰과 기관 대응 | C. 신규 사기 유형 평가와 이력·검토 연계 | 시나리오 및 확인된 사기 라벨 | 상 | 금융권 합의 임계값이 FINK 데이터에 제공된 상태가 아님 |

FINK 자체 구현은 계좌 단위 강건 통계, 평활화된 시간 빈도, 시퀀스 요약, 불균형 대응,
시간 분리 보정, 동일 탐지점 비교 및 TreeSHAP다. 공개 자료는 설계의 근거이며
기관의 비공개 가중치, 모델 파라미터, 운영 임계값은 확보되지 않았다.
"""

PRETRAINED = """# 파인튜닝 후보

| 후보와 출처 | 공개 내용 및 가중치 | 입력·학습 | FINK 제약 |
| --- | --- | --- | --- |
| [Prior Labs TabPFN](https://github.com/PriorLabs/TabPFN) | 릴리스별 사전학습 체크포인트 공개. 코드는 Apache-2.0. 기본 3.5 가중치는 비상업 라이선스, v2는 추가 출처표기가 있는 별도 라이선스 | 표형 이진분류 가능. 버전에 따라 fine-tuning 예제 제공 | GPU/메모리와 지원 행 수는 버전·피처 수에 따라 달라져 210,000행 전체 성능 및 메모리 미측정. Train 내 표본 실험 우선 |
| [IBM TabFormer](https://github.com/IBM/TabFormer) | Apache-2.0 코드와 합성 카드 데이터 다운로드 문서. 공식 README에서 재사용 가능한 학습 가중치 다운로드 확인 범위 제한 | 표형 이벤트 토큰화와 Tabular BERT/GPT 학습 레시피. 사기 분류 헤드는 별도 검증 | 거래 스키마가 다르며 GPU·RAM 요구 및 체크포인트 호환 미측정 |
| [NVIDIA Transaction Foundation Model](https://github.com/NVIDIA-AI-Blueprints/transaction-foundation-model) | Apache-2.0 저장소, 노트북, 체크포인트 경로를 문서화. 실제 가중치 다운로드 및 가중치 별도 조건은 로컬 미검증 | Llama decoder 사전학습, 임베딩 추출과 다운스트림 분류. NeMo와 GPU 중심 | IBM 합성 카드 이벤트와 FINK 분포 차이, 토크나이저와 GPU 비용. 별도 환경에서 frozen부터 검증 |
| [금융 거래 PRAGMA 연구](https://arxiv.org/abs/2604.08649) | 금융 이벤트 masked pretraining과 downstream 결과 공개. 공식 재사용 가중치 확인 범위 제한 | 토큰화된 금융 시퀀스 및 fine-tuning/embedding 연구 | 별도 허가·소스·스키마 검증이 필요 |
| [TabICL](https://github.com/yh-DMIR/TabICL) | 정형 이진분류용 공개 저장소와 checkpoint 선택 문서 | 표형 in-context 모델. 다운스트림 가중치 튜닝 및 라이선스는 버전 확인 | FINK 전체 데이터의 처리량·메모리 실측 필요 |

GPU·RAM 수치와 체크포인트 실제 다운로드는 검증하지 않았다. 사전학습 가중치 취득과
CUDA 설치는 이번 실행 범위에 포함하지 않았다.
"""

PROJECT = """# FINK 프로젝트 점검

- README, HANDOFF.local.md와 internal-server/LEDGER-API.md의 팀 아키텍처에서
  서버1은 고객 JWT와 DB1 요청, 서버2는 승인된 DB2 원장 처리, 서버3은 분석을 맡는다.
  서버3에 업무 DB 접속 정보를 전달하지 않는 기존 경계를 따른다.
- AI 서버 entrypoint는 `ai-server/start.py`이고 `controller.py`에 GET /health가 있다.
  기존 검증에서 HTTP 200을 확인했다. 탐지용 서빙과 DB 상태 업데이트는 신규 코드에서 실행하지 않는다.
- `external-server/src/main/java/external/account/AccountEntity.java`는 DB1의
  accountId, accountNo, memberId, createdAt을 보유한다. CSV의 account_id와 고객 ID 사이 매핑은 제공되지 않았다.
- External Server의 transfer 요청, incident와 progress를 저장소에서 확인했다.
  `POST /api/customer/transfers`와 `transfer.created_at/processed_at`이 요청·시점 필드다.
  `POST /api/staff/incidents/mock-detections`는 검증용 경로다.
  `IncidentMockController`와 `IncidentService.registerMockDetection`은 mock 경로이며
  운영 모델 연결의 증거와 구분된다. DB2의 AccountEntity와 LedgerRequestStore를 확인했다.
- `external-server/src/main/resources/db/init2.sql`에는 FDS-001~009, 10종 합성 시나리오,
  이상 블록 마지막 거래 라벨, 규칙별 금액·시간·수취처 패턴, incident의 저위험/고위험과 업무 흐름 검증이 있다.
  이 SQL과 입력 CSV 생성 실행 간 동일성을 확인할 생성 매니페스트는 없다.
- V1은 17개 피처, 13트리, scale_pos_weight 1.7616715932458737이며 계좌별 학습 가중치는 없다.
  야간 플래그는 입력 피처다. 기존 계좌별 유형·금액·빈도 및 수취처는 이력 요약으로 반영한다.
  V2 tuned_6은 클래스 가중치 1.3과 13트리를 사용하며 거래 간격·24시간 빈도의 중요도가 높았다.
  이전 연구의 10분 빈도는 전건 0이고 트리 분할이 없었다. V3 모델의 공통 베이스에서 제외했다.
- 백업에는 LightGBM·XGBoost·CatBoost Optuna100 가중치, LightGBM 가중치 비교,
  시드 안정성·시간순 검증·그룹 제거·기존 오류 CSV와 학습 검증 곡선 PNG가 있다.
  과거 Optuna SQLite Study와 원래 Colab 학습 코드는 해당 백업에서 확인되지 않았다.
  V3는 별도 SQLite를 사용한다. AI Hub 원천 데이터는 이번 데이터셋에 포함하지 않았다.
- 기존 설정 example 파일의 로컬 변경과 V2 연구 코드를 보존했다.
  V2의 feature_spec.md에는 17개 피처의 재계산 규칙과 10개 후보 정의가 있다.
"""

INTEGRATION = """# 연동과 모니터링 계획

External Server는 요청 및 해당 시점에 확정된 과거 이력을 얻고 AI Server에서 모델·피처 버전,
raw score, calibration 버전, 처리 시간, 직원용 설명 코드를 반환받도록 계약을 검토한다.
현재 실험은 기존 DTO·API·DB와 모델을 교체하지 않은 상태다. Python 단일 행 호출과
DB 조회·직렬화·네트워크를 포함한 종단간 부하를 별도로 측정한다.

- 정상은 원래 거래 실행 흐름, 저위험은 거래 HOLDING과 직원 검토, 고위험은 HOLDING과 소명 후보.
  임계값 후보는 모의 업무량을 측정한다. 계좌 동결과 거래 HOLDING은 별도 승인·상태 전이다.
- 요청 식별자와 모델 버전을 이용하여 중복 업무 등록을 방지하고, 장애·늦은 결과·재시도·다중 계좌를 검증한다.
  업무 상태 변경 권한은 Spring 서비스에 둔다. AI 프로세스에는 업무 DB 쓰기 권한이 필요 없다.
- 직원 화면에는 구성 가능한 사유명과 시점, 고객 안내에는 거래 확인에 필요한 정보만 표시한다.
- 지연, 결측, 점수 분포, 거래 유형·이력량별 경보율, HOLDING·소명 건수, 사후 확정 FP·FN을
  모델 버전별로 관측한다. 확정 및 결과 가용일이 있는 라벨만 피드백 학습에 사용한다.
  후보 학습 → 시점 분리 검증 → 승인 → 제한 배포 → 관측 → 롤백 경로를 둔다.
  운영 기준과 경보 예산은 팀 결정 사항이다.
"""

SEQUENCES = """# 딥러닝 공통 데이터

`data/sequence_events.parquet`는 로컬 계좌 메모리 순서로 정렬한 이벤트 저장소다.
금액, 유형, 로컬 이벤트 시각(ns), 직전 요청 간격, 동일 수취인 이전 이력 위치,
계좌 시작 위치, 현재 거래 이전 이력의 exclusive stop, split을 포함한다.
`data/sequence_queries.parquet`는 현재 이벤트 위치, target, split, 신규 개인화 피처를 제공한다.
Warm-up은 이벤트 이력에만 있다. 입력에서 split, label, 원본 식별자, 처리 결과를 제거한다.
직접 계좌 식별자를 내보내지 않으며 파일은 제한된 로컬 연구 데이터로 관리한다.

요청별 범위는 [max(account_start, history_stop-length), history_stop)이다.
`fds.personal.padded_positions`가 좌측 padding -1과 observed mask를 계산한다.
시각 동률 이벤트는 현재의 이력에 포함하지 않는다. 과거 동률 구간에서 순서를 읽는 모델은
같은 타임스탬프를 별도로 표시하거나 시간 간격 0으로 처리해야 한다.
이벤트의 동일 수취인 포인터는 윈도 밖을 가리킬 수 있으므로 시퀀스 입력에 그대로 넣지 말고
윈도 안의 관계 여부·간격 등으로 바꾼다. 8/16/32/64 후보는 config에서 바꿀 수 있다.

MLP·TabPFN은 현재 요청과 개인화 벡터를, GRU·Transformer는 과거 슬라이스 및 현재 요청을 활용한다.
별도 실행에서 Training 데이터로 정규화·토큰화한 뒤 Validation에 고정 적용한다.
독립 Test 시퀀스 내보내기 및 성능 검증은 후보·정책 확정 후 수행 대상으로 남겼다.
`training.v3_report.evaluate_scores`는 동일한 평가 계약을 제공한다.
"""


def feature_dictionary(root, features):
    definitions = {
        "history_count": "Strictly earlier account requests, all observed history",
        "history_days": "Days between first observed request and current, NaN without prior history",
        "history_sufficient": "At least five same-type events among last 64 preceding requests",
        "account_amount_mean": "Mean of same-type amounts among last 64 preceding requests",
        "account_amount_median": "Median of same-type amounts among last 64 preceding requests",
        "account_amount_std": "Population standard deviation over same-type profile",
        "account_amount_min": "Minimum of same-type profile",
        "account_amount_max": "Maximum of same-type profile",
        "account_amount_percentile": "(Count below + half count equal) / profile count",
        "amount_ratio_mean": "Current amount / profile mean",
        "amount_ratio_median": "Current amount / profile median",
        "amount_zscore": "(Current - profile mean) / population standard deviation",
        "amount_robust_zscore": "0.67448975 * (Current - profile median) / median absolute deviation",
        "day_of_week": "Current local weekday (Monday=0)",
        "is_weekend": "Current local weekday >= 5",
        "hour_sin": "Sine of continuous local time of day",
        "hour_cos": "Cosine of continuous local time of day",
        "hour_frequency": "Last 64 preceding requests in current clock hour",
        "hour_probability": "(Hour frequency + 1) / (history in sample + 24)",
        "weekday_probability": "(Matching weekday count + 1) / (history in sample + 7)",
        "time_rarity": "Negative log of hour probability",
        "request_count_7d": "Preceding requests in inclusive lower bound 7-day window",
        "prior_amount_7d": "Sum of preceding request amounts over 7 days",
        "activity_ratio_24h_7d": "7 * 24-hour count / 7-day count",
        "same_type_count_7d": "Preceding requests of current type in 7-day window",
        "previous_type_same": "Previous uniquely latest request type equals current type",
        "previous_amount_ratio": "Current amount divided by uniquely latest prior request amount",
        "gap_ratio": "Latest gap divided by median distinct-time gaps among last 64 requests",
        "recipient_prior_count": "Prior matching recipient transfer requests among last 64 requests",
        "recipient_prior_amount": "Cumulative amount of matching recipient requests in last 64",
        "recipient_last_gap": "Seconds since latest matching recipient request in last 64",
        "recipient_familiarity": "Matching recipient count divided by identifiable transfers in last 64",
        "recipient_diversity": "Distinct identifiable recipients among transfers in last 64",
        "recipient_unseen": "No matching recipient in last 64 transfer requests available to the model",
    }
    legacy = {
        "amount": "Current request amount", "request_type": "Current request type",
        "night_flag": "Current time is in 01:00 to 05:59",
        "avg_amount_3m": "Same-type completed mean over previous three calendar months",
        "count_3m": "Same-type completed count over previous three calendar months",
        "completed_count_3m": "All completed count over previous three calendar months",
        "same_hour_count_3m": "Completed requests from same clock hour over three months",
        "recent_count_1h": "Prior requests in one hour",
        "amount_ratio_3m": "Current amount divided by previous same-type completed mean",
        "same_recipient_count_7d": "Previous completed same-recipient transfers in seven days",
        "same_recipient_amount_7d": "Previous completed same-recipient transfer sum in seven days",
        "is_new_recipient": "Transfer with known recipient and no completed match in seven days",
        "last_deposit_amount": "Latest visible completed deposit amount in three months",
        "deposit_to_transfer_time": "Seconds since creation of latest visible completed deposit",
        "deposit_to_transfer_ratio": "Transfer amount divided by latest visible completed deposit amount",
        "rejected_count_1h": "Prior requests known rejected in last hour",
        "unique_recipients_12h": "Distinct recipients of previous completed transfers in 12 hours",
        "time_since_last_transaction": "Seconds since latest strictly earlier account request",
        "transaction_count_24h": "Prior account requests in 24 hours",
        "transaction_count_10m": "Prior account requests in 10 minutes",
        "transaction_amount_1h": "Prior request amount sum in one hour",
        "transaction_amount_24h": "Prior request amount sum in 24 hours",
        "amount_std_3m": "Population SD of previous same-type completed amounts in three months",
        "amount_zscore_3m": "Current amount z-score against previous same-type completed amounts",
        "amount_max_3m": "Maximum previous same-type completed amount in three months",
        "recipient_frequency_ratio": "Matching recipient share of available completed transfers in seven days",
        "transaction_hour_deviation": "Circular hours from preceding three-month request-time mean",
    }
    definitions.update({"all_" + c: definitions[c].replace("same-type", "all-type") for c in GROUPS["amount"][2:]})
    groups = {c: name for name, members in GROUPS.items() for c in members}
    zero = {"night_flag", "count_3m", "completed_count_3m", "same_hour_count_3m", "recent_count_1h",
            "same_recipient_count_7d", "same_recipient_amount_7d", "is_new_recipient", "rejected_count_1h",
            "unique_recipients_12h", "history_count", "history_sufficient", "hour_frequency", "request_count_7d",
            "prior_amount_7d", "same_type_count_7d", "transaction_count_10m", "transaction_count_24h",
            "transaction_amount_1h", "transaction_amount_24h"}
    rows = []
    for name, definition in {**legacy, **definitions}.items():
        if name in zero or name == "all_history_sufficient":
            missing = "Empty count or sum: 0"
        elif name in ("amount", "request_type", "hour_sin", "hour_cos", "day_of_week", "is_weekend"):
            missing = "Required current request value"
        elif name in ("recipient_prior_count", "recipient_prior_amount", "recipient_unseen", "recipient_diversity"):
            missing = "Nontransfer or missing recipient: NaN; valid empty history count/sum: 0"
        elif name in ("hour_probability", "weekday_probability", "time_rarity"):
            missing = "Uniform prior for cold start from additive smoothing"
        else:
            missing = "Undefined, unavailable or zero denominator: NaN where applicable"
        rows.append({"feature": name, "group": groups.get(name, "all_type_amount" if name.startswith("all_") else "v2"),
                     "definition": definition, "missing": missing, "source": "local request and account history",
                     "online_available": "yes, as-of prior requests and visible outcomes", "challenger_input": name in features})
    pd.DataFrame(rows).to_csv(root / "results/feature_dictionary.csv", index=False)


def write_reports(args, root, runs, comparison, bench, operations, challenger, pick, partitions):
    reports = root / "reports"
    feature_dictionary(root, runs.features[challenger])
    verify = json.loads((root / "results/v1_restore.json").read_text(encoding="utf-8"))
    integrity = json.loads((root / "results/feature_integrity.json").read_text(encoding="utf-8"))
    internal = json.loads((root / "results/feature_selection.json").read_text(encoding="utf-8"))
    absolute = comparison.loc[challenger]
    v1 = comparison.loc["EXP-00_V1"]
    a = comparison.loc[["EXP-13_raw", "EXP-13_platt", "EXP-13_isotonic"], "brier"]
    safe_cal = comparison.reindex(["EXP-13_safe_raw", "EXP-13_safe_platt", "EXP-13_safe_isotonic"])["brier"]
    safe_cal_note = (
        f"흐름 피처를 제외한 기본 모델 추가 비교 Brier raw {safe_cal.iloc[0]:.8f}, "
        f"Platt {safe_cal.iloc[1]:.8f}, isotonic {safe_cal.iloc[2]:.8f}."
        if safe_cal.notna().all() else "흐름 피처를 제외한 기본 모델의 추가 보정 결과는 이 실행에서 확인되지 않았다."
    )
    errors = pd.read_csv(root / "results/error_segments.csv", encoding="utf-8")
    by_type = errors.loc[errors.dimension.eq("request_type")].pivot_table(
        index=["model", "value"], columns="outcome", values="size", aggfunc="sum", fill_value=0,
    )
    types = ["| 모델 | 거래 유형 | TP | FP | FN |", "| --- | --- | ---: | ---: | ---: |"]
    for (name, kind), row in by_type.iterrows():
        types.append(f"| {name} | {kind} | {row.get('TP', 0):.0f} | {row.get('FP', 0):.0f} | {row.get('FN', 0):.0f} |")
    note = {
        "industry_fds_research.md": INDUSTRY,
        "pretrained_model_research.md": PRETRAINED,
        "project_audit.md": PROJECT,
        "integration_plan.md": INTEGRATION,
        "deep_learning_data_spec.md": SEQUENCES,
        "data_validation_report.md": f"""# 데이터 및 누수 검증
원본과 기존 Parquet ID·split {integrity['aligned_id_split_count']:,}건 일치.
Warm-up 59,600건, Train 210,000건, Validation 45,000건, Test 45,000건.
V1 비교 결과 {verify}. 신규 특성 {integrity['reference_rows']:,}행,
개인화 모델 미래 삭제 및 결과·라벨 변경 {integrity['temporal_prefix_rows']:,}행 확인.
실제 미확정 상태 검증 {integrity['availability']}. 동일 시각과 미확정 결과 제외.
상태·시간·계좌 ID·룰 결과는 ML 피처에 직접 포함하지 않는다. 계좌 ID·수취인 문자열은 집계에서만 사용한다.
저장 룰/라벨 교차표, 신규 피처별 범위·결측·저카디널리티 검사를 results에서 확인할 수 있다.
SQL은 시나리오 기반 라벨 생성 구조를 보여준다. 입력 CSV에 시나리오 컬럼이 없어
라벨 생성 동일성 및 실제 사기 일반화는 확인 범위에 한계가 있다.
독립 Test의 split 및 ID 일치만 확인했다.
""",
        "customer_time_analysis.md": f"""# 계좌 행동 및 시간대 실험
거래금액 프로파일은 최근 64개 이전 요청 중 동일 유형 또는 전체 유형으로 비교했다.
시간대 공통 입력, 주기성, 계좌별 시간 빈도, 적은 이력에서 평활화한 희소성, 결합 실험을 각각 실행했다.
단일 그룹 선택 기준은 Train 내부 검증의 기준 모델 AP {internal['baseline_inner_ap']:.6f}다.
그룹별 내부 AP {internal['group_inner_ap']}. 선택된 그룹 {internal['selected_groups']}.
거래 흐름 그룹의 외부 Validation AP는 {comparison.loc['EXP-03_flow', 'ap']:.6f}였다.
시간순으로 나눈 Train 내부에서도 동일한 생성 시나리오가 반복될 수 있다.
흐름 그룹을 제외한 REC 계열은 이 관측 이후의 후속 실험이며 독립 검증용 결과는 아니다.
신규 시간대 사용자 가중치는 적용하지 않았다. 계좌별 시간 프로파일은 식별자를 가린 5개 예시와 전체 분포를 저장했다.
""",
        "calibration_report.md": f"""# 시간 분리 보정 및 업무량
Train 내부 기본 학습 {partitions['base_fit_rows']:,}건, 앙상블 학습 {partitions['stack_rows']:,}건,
보정 {partitions['calibration_rows']:,}건을 시간으로 분리하고 외부 Validation에서 평가했다.
Brier raw {a.iloc[0]:.8f}, Platt {a.iloc[1]:.8f}, isotonic {a.iloc[2]:.8f}.
{safe_cal_note}
이 수치는 합성 라벨과 특정 기준 모델의 보정 실험에 대한 값이다. 실제 은행 사기율에는 실측 보정이 필요하다.
고위험 임계값 예시는 Validation FPR 0.5%를 시나리오로 두어 후보 경보 중 높은 점수만 집계했다.
0.5%는 비교용 예시이며 운영 목표는 미확정이다. HOLDING, 직원 검토, 자동 소명은 가정한 분기 건수다.
""",
        "error_analysis.md": f"""# 오탐 및 미탐 분석
V3 비교후보 {challenger}는 V1 매칭 운영점에서 TP {absolute.tp:.0f}, FP {absolute.fp:.0f}, FN {absolute.fn:.0f}.
V1 대비 FP {absolute.fp-v1.fp:+.0f}, FN {absolute.fn-v1.fn:+.0f}.

{chr(10).join(types)}

거래 유형별 위험 전환, 점수 중앙값, 금액·계좌이력·시간대·시간희소성·수취인 분포를 results/error_segments.csv에서 확인할 수 있다.
error_disagreements.csv는 V1과 추천 후보의 판정 전환을 유형·라벨별로 집계한다.
시나리오별 교차검증은 CSV에 시나리오 라벨이 없어 보류했다.
synthetic_stress_pairs.csv는 별도로 구성한 4개 변화 유형의 쌍별 점수 민감도를 기록한다.
이 표는 실제 사기 재현율을 추정하는 데 사용하지 않는다.
가중치, 피처군 제거, 임계값, 이력 부족과 분포 이동은 독립적으로 확인하는 가설이다.
트리 기여량과 합성 표본의 차이만으로 실제 사고 원인을 확정할 수 없다.
""",
        "explainability_report.md": """# TreeSHAP 및 직원 설명
세 트리 모델의 native TreeSHAP을 Validation 고정 샘플에서 계산한다.
SHAP과 기준점의 합이 각 모델 raw margin과 일치하는지 확인한다. 평균 절대 기여,
피처군 합, 익명 FP/FN의 방향성 기여, summary 및 beeswarm을 저장한다.
직원 사유명으로 계좌 평소 금액 대비 편차, 최근 활동량 차이 등을 표현할 수 있으며
고객 안내 문구는 내부 룰과 민감정보를 공개하지 않는다. 기여량은 인과 또는 범죄 확정 근거로 해석할 수 없다.
""",
        "next_steps.md": """# 남은 검증
- 실사 라벨 및 합성 생성 버전, 일부 시나리오를 통째로 제외하는 독립 검증 자료를 확보한다.
- 현재 미래 외부 Test는 모델과 평가 정책을 동결한 후 별도 실행한다.
- 온라인·배치 피처 동등성, 트래픽·동시 요청·처리 지연, 인시던트와 소명 업무량을 검증한다.
- 독립 보정 기간 및 감독자 승인, 거래유형별 이체·출금 미탐 비용 검토가 필요하다.
- TabPFN/TabFormer/TFM의 라이선스와 가중치 해시, 자원 요구를 별도 환경에서 검증한다.
  AI Hub 데이터가 필요하면 입력과 결과 계보를 이 실행과 분리한다.
""",
    }
    rows = ["| 모델 | AP | ROC-AUC | Recall | Precision | FPR | TP / FP / FN |",
            "| --- | ---: | ---: | ---: | ---: | ---: | --- |"]
    general = ["EXP-00_V1", "V2", "EXP-05_integrated", "EXP-06_selected", "EXP-07_lightgbm",
               "EXP-08_xgboost", "EXP-09_catboost", "EXP-11_rules", "EXP-12_stacking", challenger]
    for name in dict.fromkeys(general):
        m = comparison.loc[name]
        rows.append(f"| {name} | {m.ap:.6f} | {m.roc_auc:.6f} | {m.recall:.2%} | {m.precision:.2%} | "
                    f"{m.fpr:.2%} | {m.tp:.0f} / {m.fp:.0f} / {m.fn:.0f} |")
    note["final_model_report.md"] = f"""# FINK V3 최종 Validation 보고서

연구 추천 후보 **{pick}**, V3 단일 모델 비교후보 **{challenger}**.
채택 비교는 V1·V2 모두 대비 AP 상승 및 V1 탐지 건수 이상에서 FP 감소를 요구했다.
Validation으로 후보를 비교했으므로 운영 전환의 근거에는 별도 검증이 필요하다.
모델당 Optuna 예산 {args.trials}회, CPU 스레드 {args.threads}개. 전체 실험은 experiment_history.csv 참조.

{chr(10).join(rows)}

비교후보 단일 거래 추론 P50 {bench.loc[challenger, 'p50_ms']:.3f}ms,
P95 {bench.loc[challenger, 'p95_ms']:.3f}ms, P99 {bench.loc[challenger, 'p99_ms']:.3f}ms.
측정은 준비된 피처의 Python 호출이며 DB·네트워크 지연을 포함하지 않는다.
메모리는 하나의 공용 실행 프로세스의 시점별 working set과 peak로 기록했다.
모델별 독립 메모리와 운영 한도 검증은 별도 측정이 필요하다.

## 실행 명령

```powershell
.venv/Scripts/python.exe -X utf8 -m fds_model.training.v3 --workspace '{args.workspace}' --csv '{args.csv}' --run-name {args.run_name}_repro --trials {args.trials} --threads {args.threads}
```

ai-server에서 실행한다. 중단된 동일 세션은 동일 명령에 --resume을 붙인다.
새 코드·데이터 또는 실험 예산을 변경하면 새 run-name을 사용한다.
"""
    for filename, content in note.items():
        (reports / filename).write_text(content, encoding="utf-8")
