# FINK FDS V8 Phase 3 · 복구 완료

**Phase 4 진입 WARN.** 장기 행동 이력과 피드백 시점 검사를 통과했다. F5의 관측 유사성과 선택적 검토 편향을 별도로 관리한다. 실제 고객 정보가 없는 계좌 단위 합성 연구다.

[최종 보고서와 쉬운 설명](reports/final_phase3_report.md) · [ML·DL 공통 계약](CONTRACT.md) · [진행 상태](research_status.json)

| 자료 | 내용 |
|---|---|
| [생성기](reports/generator_implementation.md) · [구조 독립성](reports/structure_independence_report.md) | G0~G2 대조, 시드와 판정 기준 |
| [행동 프로필](reports/behavior_profile_report.md) · [시나리오](reports/scenario_coverage_report.md) | 90·180일 이력, 일반·스트레스·F8 |
| [피드백](reports/feedback_simulation_report.md) · [누수](reports/leakage_audit_report.md) | 정상 확정 도착, 미학습 시나리오 한계 |
| [데이터 품질](reports/data_quality_report.md) · [검증 환경 동결](reports/validation_freeze_report.md) | 역할·표본 수·중복·시점 |
| [복구·재현](reports/reproducibility_report.md) · [사전 계약](config/P3.2.md) | 검증 실행 순서와 무결성 |
| [기존 그래프 20개](reports/figures.md) · [기간](figures/21_coverage.png) · [확정](figures/22_maturity.png) · [장기 변화](figures/23_long.png) | 합성 자료 시각화 23개 |
| [데이터 목록](results/verified_files.csv) · [입력 허용 목록](config/model_inputs.json) | 데이터 82개 경로·스키마·행 수·SHA-256 |
| [백업](exports/FINK_FDS_V8_Phase3_P3.2.zip) · [체크섬](exports/FINK_FDS_V8_Phase3_P3.2.zip.sha256) · [검증 결과](exports/verification.json) | ZIP 외부 보관 자료 |

기본 분기와 장기 분기는 동일한 평가 행을 사용한다. [롱 분기](data/long/)는 추가 이력과 계산 피처만 보관하므로 전체 ZIP을 함께 사용한다. 소명 신청 자체, 감사용 라벨, 생성 메타데이터는 거래 시점의 입력으로 쓰지 않는다.
