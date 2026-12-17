# FINK FDS 연구 인수인계

## 중단 시점

근본 원인 감사까지 완료했다. 감사 결과와 통계 체크포인트는 연구 폴더에 저장되어 있다. 이 인수인계 시점에 확인한 Python 학습 프로세스는 없었으며, 새로 저장할 실행 중 체크포인트도 없었다. 추가 학습과 대규모 분석은 중단한다.

연구 기준 모델은 **LightGBM V2 `tuned_6`**이다. 원본 Validation에서 AP `0.291513`, 탐지 409건, 오경보 1,260건이었다. 기존 임계값을 신규 합성 환경 NOVEL-613에 적용했을 때 AP는 `0.035562`, 탐지는 519건 중 22건이었다. V6 비용 민감형 연구는 보류 상태다.

| 상태 | 내용 |
| --- | --- |
| 완료 | V1 복원, V2~V5 2차 실험, 별도 합성 환경의 고정 임계값 평가, 근본 원인 감사 |
| 저장 확인 | 감사 최종 보고서 및 입력 해시, V5 1차 데이터 매니페스트, V5 2차 동결 모델·임계값 매니페스트, V2 모델 설정 |
| 남음 | 시나리오별 라벨 근거 확보, 요청 시점에 가용한 원장·기기 정보의 팀 협의, 순서 정보의 증분 효과 검증 |
| 보류 | V6, 독립 Test 라벨 조회·평가, 운영 임계값 변경, DB 변경, 모델 배포 및 추가 학습 |

## 주요 경로

연구 루트는 `C:/Users/yoohy/FINK_FDS_Research`이다. 아래 연구 경로는 이 루트 기준이다.

| 용도 | 경로 |
| --- | --- |
| 근본 원인 감사 결과 | `FINK_FDS_Fundamental_Audit/final_audit_report.md` |
| 감사 재개 체크포인트 | `FINK_FDS_Fundamental_Audit/checkpoints/inputs.json` 및 같은 폴더 상위의 통계 CSV |
| DB 정보의 사용 가능 범위 | `FINK_FDS_Fundamental_Audit/feature_availability_matrix.csv` |
| V2 기준 모델과 임계값 | `FINK_FDS_V2/models/tuned_6.txt`, `FINK_FDS_V2/config/model_config.json` |
| V5 1차 데이터와 체크포인트 | `FINK_FDS_V5/dataset_manifest.json`, `FINK_FDS_V5/checkpoints/` |
| V5 2차 동결 설정 및 최종 보고서 | `FINK_FDS_V5/phase2_20261211/checkpoints/novel_freeze.json`, `FINK_FDS_V5/phase2_20261211/reports/final_model_report.md` |
| V3 딥러닝 자료와 평가 계약 | `FINK_FDS_V3/reports/deep_learning_data_spec.md`, `FINK_FDS_Followup_20261211_v1/common_evaluation_spec.md` |
| 저장소의 감사 코드 | `ai-server/fds_model/training/fundamental_audit.py`, `ai-server/fds_model/training/fundamental_reports.py` |

감사 코드 기준 커밋은 `5b9a6d2`다. 원본 CSV는 `C:/Users/Public/Documents/fink_fds_full.csv`에 있다. V1은 연구 루트의 `backup/V1`에 있다.

## VS Code PowerShell 명령

아래 명령은 향후 재개용이며 이번 인수인계에서는 실행하지 않았다. VS Code에서 저장소 루트를 연 상태로 PowerShell 터미널에서 실행한다.

```powershell
Set-Location .\ai-server
$research = 'C:/Users/yoohy/FINK_FDS_Research'
$audit = Join-Path $research 'FINK_FDS_Fundamental_Audit'
Get-Content -Encoding UTF8 (Join-Path $audit 'final_audit_report.md')
```

**체크포인트를 사용해 감사 보고서만 재생성**하려면, 아래 검사가 통과한 뒤 실행한다. 통계 CSV가 빠진 경우에는 명령을 중단해 재계산을 방지한다. 보고서와 일부 그래프는 같은 감사 폴더에 다시 저장된다.

```powershell
$required = @(
    'checkpoints/inputs.json',
    'feature_separability_analysis.csv',
    'signature_conflicts.csv',
    'nearest_overlap.csv',
    'auxiliary_overlap.csv',
    'difficulty_by_segment.csv',
    'domain_conditional_shift.csv'
)
foreach ($file in $required) {
    if (-not (Test-Path -LiteralPath (Join-Path $audit $file) -PathType Leaf)) {
        throw "감사 체크포인트 또는 통계 파일 누락 $file"
    }
}
.\.venv\Scripts\python.exe -X utf8 -m fds_model.training.fundamental_audit --workspace $research --output $audit --resume
```

**감사를 처음부터 재현**할 때는 재개 승인을 받은 뒤 새 출력 경로를 사용한다. 통계 계산과 저장 모델 재채점이 포함되며 모델을 새로 학습하지 않는다.

```powershell
$repro = Join-Path $research ('FINK_FDS_Fundamental_Audit_repro_' + (Get-Date -Format 'yyyyMMdd_HHmmss'))
.\.venv\Scripts\python.exe -X utf8 -m fds_model.training.fundamental_audit --workspace $research --output $repro
```

향후 모델 연구 재개 명령은 각각 `FINK_FDS_V5/reproduction_commands.md` 및 `FINK_FDS_V5/phase2_20261211/reports/reproduction_commands.md`에 있다. 이 학습 명령은 체크포인트가 없으면 모델을 적합하므로 현재 중단 상태에서는 실행하지 않는다.
