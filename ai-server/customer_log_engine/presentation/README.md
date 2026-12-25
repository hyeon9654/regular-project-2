# 발표 자료

모든 수치는 합성 자료의 결과다. 슬라이드에도 이 사실을 함께 적는다. **시간대 규칙(TX05)의 이전 성능 수치는 개선 성과로 쓰지 않는다.**

PPT 4-4~4-6을 고칠 문안은 [SLIDE_GUIDE.md](SLIDE_GUIDE.md)에 있다. 전달용 폴더와 ZIP은 `ai-server`에서 `python -B -m customer_log_engine.policy_study.build_package <새 폴더> <테스트 기록 폴더>`로 만든다. [PACKAGE_README.md](PACKAGE_README.md)는 그 폴더의 안내문이다.

## 그래프

|순서|파일|보여주는 것|함께 말할 내용|원본 수치|
|---|---|---|---|---|
|1|[05_v2_amount.png](05_v2_amount.png)|V2 점수와 거래 금액|600만 원과 60억 원의 점수가 같다. 가상 입력 한 조건의 결과다|저장된 V2로 계산|
|2|[01_label_bias.png](01_label_bias.png)|TX05 효과가 사라지는 과정|정상거래만 시간을 옮긴 처리를 없애면 3.1배가 0.7배가 된다|`results/bias_study/tx05_by_time.csv`|
|3|[02_time_share.png](02_time_share.png)|독립 자료의 재검증|이상거래의 25%가 시간 이상일 때도 V2 임계값만 낮춘 것보다 96건을 덜 찾았다|`results/bias_study/independent_policies.csv`|
|4|[03_personal_models.png](03_personal_models.png)|모델 6개 비교|재학습 모델은 평가 자료와 같은 생성기로 배웠다. V2보다 우수하다고 말하면 안 된다|`results/personal_study/personal_models.csv`|
|5|[04_personal_gain.png](04_personal_gain.png)|행동 피처의 이득과 손해|학습과 다른 자료에서는 234건을 덜 찾았다|`results/personal_study/personal_pairs.csv`|
|6|[06_structure.png](06_structure.png)|최종 구조|회색 경로는 기본 꺼짐이고 판정에 쓰이지 않는다|코드 구조|
|7|[07_service_performance.png](07_service_performance.png)|검사를 켜고 끈 응답 시간|개발 PC에서 가상 고객 40명으로 측정했다. 운영 성능이 아니다|`hybrid_fds/results/load_summary.csv`|

[cases.md](cases.md)는 엔진이 근거를 설명하는 사례이고 [core_code.md](core_code.md)는 핵심 Python 코드다. 자세한 표와 실험 조건은 [연구 결과](../RESULTS.md)에 있다.

`earlier/`의 그래프는 철회한 결론의 기록이다. 편향을 발견한 과정을 설명할 때만 쓴다.

## 발표 흐름

1. **기존 LightGBM의 한계.** V2는 원래 검증 자료의 90%를 찾는다. 이상거래의 모습이 다른 자료에서는 4~8%만 찾는다.
2. **Python 엔진 개발.** 고객의 평소 거래와 비교하고 근거를 설명한다.
3. **규칙과 조합 검증.** 새 후보 규칙 8개는 채택하지 못했다. 6개는 근거가 부족했고 2개는 평가할 자료가 없었다.
4. **TX05의 가능성 발견.** 네 자료에서 모두 좋아 보였다.
5. **라벨과 규칙의 중첩 발견.** 자료를 만들 때 정상거래만 선호 시간대로 옮긴 것이 원인이었다.
6. **독립 재검증.** 편향을 없앤 새 자료에서 기준을 통과하지 못해 추천을 철회했다.
7. **개인화 LightGBM.** 행동 피처는 도움이 됐지만 이상거래의 모습이 바뀌면 손해였다.
8. **최종 선정.** V2를 유지하고 엔진은 거래 판정과 분리해 기록만 한다.

## 결론 슬라이드 문안

- 좋아 보인 결과를 다시 검증해 합성 자료의 편향을 찾았고, 추천을 철회했다.
- 연속형 행동 피처는 같은 경보 수에서 이상거래 182건을 더 찾았다. 편향을 통제하면 89건이었다.
- 자료의 가정이 바뀌면 결론도 바뀌었다. 그래서 운영 모델은 V2를 유지했다.

## 한계 슬라이드 문안

- 실제 고객 자료로 확인하지 않았다.
- 시간 이상 비율 25%는 연구용 가정이다.
- 이력이 적은 고객의 이상거래는 33건뿐이라 결론을 내리기 어렵다.
- 서비스 연결은 개발 PC에서 가상 데이터로만 시험했다. 운영에서는 켜지 않았다.
