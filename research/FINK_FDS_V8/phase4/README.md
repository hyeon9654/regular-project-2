# FINK FDS V8 Phase 4 · WARN

[최종 보고서와 쉬운 설명](reports/final_phase4_report.md) · [그림 24개](reports/figures.md) · [공통 계약](CONTRACT.md) · [상태](research_status.json)

**다음 연구의 기준은 B0와 B2다.** 별도 합성 파일럿에서 평균 탐지율 94.63%를 유지하며 오경보율이 61.14%에서 53.78%로 내려갔다. 단기 이력의 한계와 높은 경보 부담을 고려해 Phase 5는 통제 연구로 한정한다.

- [기준 모델](reports/baseline_report.md)
- [장기 이력과 표본](reports/long_history_comparison.md)
- [금액](reports/amount_feature_report.md)
- [시간](reports/time_feature_report.md)
- [거래 빈도](reports/frequency_feature_report.md)
- [수취처](reports/recipient_feature_report.md)
- [적응형 프로필](reports/adaptive_profile_comparison.md)
- [일회성 고액](reports/oneoff_high_amount_report.md)
- [지속적 변화](reports/behavior_drift_report.md)
- [오염](reports/profile_contamination_report.md)
- [피드백](reports/feedback_effect_report.md)
- [그룹 제거](reports/ablation_study.md)
- [평가와 희귀 시나리오](reports/evaluation_protocol.md)
- [재현 방법](reports/reproducibility_report.md)
- [최종 보고서와 쉬운 설명](reports/final_phase4_report.md)

[사전 규칙](config/protocol.md) · [선택 결과](config/selection.json) · [동결 기준](config/frozen.json) · [세 시드 조정 결과](results/tune_seeds.csv) · [파일럿 결과](results/pilot_seeds.csv) · [불확실성](results/bootstrap.csv)

백업은 exports/FINK_FDS_V8_Phase4.zip이며 같은 폴더에 SHA-256과 verification.json이 있다. 원자료 재계산에는 별도 P3.2가 필요하다. 모델 및 데이터는 연구 전용이다.
