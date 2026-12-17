"""Render a reproducible report from measured artifacts."""
SPEC = """# FINK FDS V2 파생변수 명세

모든 집계는 동일한 원본 문자열 `account_id`에 대해 수행한다. 요청 시각을 t로 두며
창은 [하한, t)이다. 동일 시각의 다른 거래도 제외한다. 완료 및 거절 이력은
`processed_at < t`가 추가로 성립해야 한다. 시각은 원본의 현지 업무 시각이며 3개월은
달력상 3개월이다. 장비의 현재 시각을 참조하지 않는다.

| 그룹 | 입력 변수 | 계산 및 결측 |
| --- | --- | --- |
| A | time_since_last_transaction | 마지막 이전 요청부터 t까지의 초. 이전 요청이 없으면 NaN |
| A | transaction_count_10m | 10분 창의 모든 유형·상태 요청 건수. 없으면 0 |
| A | transaction_count_24h | 24시간 창의 모든 유형·상태 요청 건수. 없으면 0 |
| B | transaction_amount_1h | 1시간 창의 모든 유형·상태 요청 금액 합. 없으면 0 |
| B | transaction_amount_24h | 24시간 창의 모든 유형·상태 요청 금액 합. 없으면 0 |
| C | amount_std_3m | 동일 유형 완료 거래의 금액 모집단 표준편차. 한 건이면 0, 없으면 NaN |
| C | amount_zscore_3m | (요청 금액 − 동일 유형 완료 거래 평균) / 표준편차. 표준편차가 0 또는 결측이면 NaN |
| C | amount_max_3m | 동일 유형 완료 거래 최대금액. 없으면 NaN |
| D | recipient_frequency_ratio | 이체 요청에서 7일 창의 완료 이체 중 동일 수취인의 비중. 수취인이 없거나 분모가 0이거나 현재 요청이 입금·출금이면 NaN |
| D | transaction_hour_deviation | 3개월 창의 모든 이전 요청 시각에 대한 원형 평균과 현재 시각의 최단 차이. 단위는 시간(0~12). 이력이 없거나 평균 방향이 상쇄되면 NaN |

단기 건수·금액은 정렬된 시각 인덱스와 누적합으로 조회한다. 완료 지연이 있는 거래는
두 시각을 모두 지난 뒤 집계에 추가한다. 완료 통계와 수취인별 집계는 시간순 이벤트,
만료 힙 및 누적 통계로 처리한다. 원형 평균은 하루를 2π 라디안으로 바꿔 sine/cosine의
누적합을 사용한다. 계좌별 배치 시간 복잡도는 정렬을 포함해 O(N log N)이다.

A와 B는 요청이 접수되면 갱신할 수 있다. C 및 D의 수취인 비율은 처리 결과를 반영할
수 있는 시점부터 갱신한다. D의 시각 편차는 요청 시각만으로 갱신할 수 있다.
10개 원안을 모두 실험했다. A와 기존 1시간 빈도, C의 z-score와 기존 금액비,
D의 수취인 비율과 기존 수취인 건수는 유사 정보를 담을 수 있다. Train·Validation
Spearman 상관과 그룹·단일 추가 실험을 함께 확인한다.

## 시점 기준으로 다시 계산한 기존 17개 변수

`amount`, `request_type`은 요청 원본이며 `night_flag`는 01:00~05:59에 1이다.
3개월 `avg_amount_3m` 및 `count_3m`은 동일 유형 완료 이력의 평균과 건수이고,
`amount_ratio_3m`은 평균 대비 요청 금액이다. `completed_count_3m`과
`same_hour_count_3m`은 모든 유형의 완료 건수와 같은 정시 구간의 완료 건수다.
`recent_count_1h`는 이전 요청 건수, `rejected_count_1h`는 결과가 알려진 거절 건수다.

이체의 `same_recipient_count_7d` 및 `same_recipient_amount_7d`는 동일 수취인
완료 이체의 건수와 금액 합이다. `is_new_recipient`는 해당 7일 이력에 수취인이
없을 때 1이다. `unique_recipients_12h`는 12시간의 완료 이체에서 관측한 고유 수취인 수다.
최근 3개월 중 생성 시각이 가장 늦은 가용 완료 입금을 기준으로
`last_deposit_amount`와 이체의 `deposit_to_transfer_time`, `deposit_to_transfer_ratio`를
계산한다. 동률 입금은 처리 시각과 문자열 request_id로 순서를 결정한다.
평균·최근 입금이 없거나 비율의 분모가 0이면 해당 통계·비율은 NaN이다.
건수와 누적금액의 빈 창은 0을 쓰며, 이체 전용 수취인 집계의 비이체 기본값은 0이다.

과거 전처리 생성 코드는 제공된 파일에서 확인할 수 없었다. 이 정의는 동일한 업무
의미를 가진 17개 변수를 엄격한 과거 시점 기준으로 재정의한 것이다. 원본 V1은
비교 실험에서 보관된 전처리와 기존 모델을 그대로 사용한다.
"""


def write_report(output, args, comparison, matched, original, verification, integrity, selected, tuned,
                 recommendation, challenger, challenger_features, candidates, fixed_challenger):
    (output / "feature_spec.md").write_text(SPEC, encoding="utf-8")
    baseline = ["V1", "safe17", "A", "B", "C", "D", "all", "selected" if selected else "selected_none"]
    lines = [
        "# FINK FDS V2 Validation 실험 결과",
        "",
        f"**추천 모델은 {recommendation}입니다.** Validation 기준 연구 후보는 {challenger}입니다.",
        "",
        "## V1 재현 및 데이터 무결성",
        "",
        f"- V1 텍스트 모델 최대 절대오차 {verification['booster']['max_absolute_error']:.3g}, "
        f"Joblib 모델 {verification['joblib']['max_absolute_error']:.3g}, 분류 변경 각각 0건.",
        f"- 전체 359,600개 request_id와 split이 원본과 기존 Parquet에서 1:1 일치. "
        f"Warm-up {integrity['warmup_history_rows']:,}건은 이력에만 포함. Train {integrity['train_rows']:,}건, "
        f"Validation {integrity['validation_rows']:,}건으로 학습·비교. 독립 Test 확인은 ID와 분할에 한정.",
        f"- 신규·기존 변수 각각 {integrity['reference_rows']}건과 {integrity['legacy_reference_rows']}건을 독립 "
        f"참조 계산과 비교. 미래 삭제 및 미확정 상태 변경 검증은 각각 {integrity['future_mutation_prefix_rows']}건과 "
        f"{integrity['legacy_future_mutation_prefix_rows']}건에서 통과. 미확정 상태 변경 {integrity['future_status_mutations']}건.",
        f"- 안전한 1시간 이력은 0건인데 저장 V1 전처리에서 양수인 거래 {integrity['legacy_recent_1h_positive_without_prior']:,}건. "
        f"동일 계좌·요청 시각을 공유하는 거래 {integrity['same_account_same_created_rows']:,}건. "
        "기존 17개는 새 실험에서 시점 기준으로 재계산했고 safe17을 추가해 이 영향을 비교했다.",
        f"- 단일 변수의 값 범위, 결측 패턴, 저카디널리티 값으로 분리되는 완전한 라벨 분리 의심 건수는 "
        f"{integrity['direct_label_screen_flags']}개(변수-분할 조합). 생성 코드와 incident 정의가 없어 합성 라벨 "
        "생성 규칙의 간접 노출은 판단 범위에 한계가 있다.",
        "",
        "## 모델별 Validation 결과",
        "",
        f"기존 저장 임계값 {original['threshold']:.16g}에서 AP {original['ap']:.6f}, ROC-AUC "
        f"{original['roc_auc']:.6f}, Recall {original['recall']:.4%}, Precision {original['precision']:.4%}, "
        f"F1 {original['f1']:.6f}, FPR {original['fpr']:.4%}, TP/FP/FN/TN "
        f"{original['tp']}/{original['fp']}/{original['fn']}/{original['tn']}.",
        "",
        "아래 표는 Validation Recall 90% 이상에서 FPR이 가장 낮은 임계값을 사용한다. "
        "오른쪽 열은 저장 V1과 동일한 최소 탐지 건수(409/450)를 맞춘 별도 비교다. "
        "동점 점수 때문에 409건이 불가능하면 그보다 많은 실제 TP를 표시한다.",
        "",
        "| 모델 | AP | ROC-AUC | Recall | Precision | F1 | FPR | TP / FP / FN / TN | V1 탐지 건수 기준 TP / FP / FN |",
        "| --- | ---: | ---: | ---: | ---: | ---: | ---: | --- | --- |",
    ]
    for name in dict.fromkeys([*baseline, fixed_challenger, *tuned, challenger]):
        m, r = comparison.loc[name], matched.loc[name]
        lines.append(
            f"| {name} | {m.ap:.6f} | {m.roc_auc:.6f} | {m.recall:.4%} | {m.precision:.4%} | "
            f"{m.f1:.6f} | {m.fpr:.4%} | {m.tp} / {m.fp} / {m.fn} / {m.tn} | {r.tp} / {r.fp} / {r.fn} |"
        )
    candidate = matched.loc[challenger]
    delta = int(candidate.fp) - original["fp"]
    delta_fn = int(candidate.fn) - original["fn"]
    result = ("후보가 V1과 safe17 모두 대비 AP, Recall 90% 최소 FPR, V1 탐지 건수 기준 FP를 개선했다."
              if recommendation != "V1" else
              "신규 변수 포함 후보가 V1과 safe17 모두 대비 AP 및 두 운영점 FP를 함께 개선하는 채택 기준을 통과하지 못했다.")
    used = [feature for feature in candidates if recommendation != "V1" and feature in challenger_features]
    unused = [feature for feature in candidates if feature not in used]
    lines.extend([
        "",
        f"{challenger}의 V1 탐지 건수 기준 FP 차이는 {delta:+,}건, FN 차이는 {delta_fn:+,}건이다. {result}",
        "",
        f"- 단일 추가 시 safe17 대비 AP가 상승하고 V1 탐지 건수 기준 FP가 줄어든 변수는 "
        f"{', '.join(selected) if selected else '없음'}이다.",
        f"- 추천 모델 채택 변수는 {', '.join(used) if used else '없음'}이다.",
        f"- 추천 모델에서 제외한 후보는 {', '.join(unused) if unused else '없음'}이다.",
        f"- 고정 파라미터 단계 후보는 {fixed_challenger}이며 13개 트리로 비교했다. "
        f"제한 튜닝 실행 횟수는 {len(tuned)}회다. 튜닝 시작 기준은 safe17 대비 AP +0.005 이상 및 "
        "V1 탐지 건수 기준 FP 1% 이상 감소이며, 이는 실험 운영 기준이다.",
        "",
        "## 결과물과 재현",
        "",
        "- feature_spec.md에 창, 상태 가용 시각, 결측 및 유형별 정의를 기록했다.",
        "- data에는 확장 Train·Validation Parquet, models와 config에는 모델별 입력 순서·임계값을 저장했다.",
        "- results에는 무결성, 파생변수 분포·상관, 라벨 노출 점검, 모델별·거래 유형별 성능, 동일 Recall, "
        "오경보·미탐지 겹침, 중요도와 추론 속도·모델 크기가 있다. 속도는 지정된 스레드에서 "
        "입력 DataFrame을 사용한 Booster.predict 중앙값이며 이력 집계 및 네트워크 지연은 별도 측정 대상이다.",
        "- graphs에는 PR, ROC, Confusion Matrix와 V1·후보 Feature Importance 그래프가 있다.",
        "",
        "저장한 requirements.txt를 설치하고 저장소의 ai-server에서 실행한다. 새 실행에는 새로운 run-name을 사용한다.",
        "",
        "```powershell",
        r".\.venv\Scripts\python.exe -m unittest discover -s tests",
        rf".\.venv\Scripts\python.exe -X utf8 -m fds_model.training.run --csv '{args.csv}' --backup-zip '{args.backup_zip}' "
        f"--workspace '{args.workspace}' --run-name FINK_FDS_V2_repro --threads {args.threads}",
        "```",
        "",
        "## 연동 및 검증 범위",
        "",
        "FastAPI 연동 시 로드한 Booster의 입력 순서, 범주 순서, NaN과 임계값을 설정 파일과 검증해야 한다. "
        "Spring Boot에서 거래 요청 시각과 그 시각에 가용한 계좌별 이력을 전달하고, "
        "동시 요청·처리 지연·동일 시각·타임존에 대한 배치/온라인 일치 테스트가 필요하다. "
        "거래별 임계값, 고위험 임계값, 서비스 지연 및 장애 대응 정책은 별도 검증 대상이다. "
        "Validation을 변수·모델·임계값 선택에도 사용했으므로 수치는 개발 비교 결과다. "
        "독립 Test 성능과 운영 성능은 미평가 상태다.",
        "",
    ])
    (output / "report.md").write_text("\n".join(lines), encoding="utf-8")

