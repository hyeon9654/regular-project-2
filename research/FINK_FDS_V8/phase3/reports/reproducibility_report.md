# 복구 및 재현성

복구 전 파일 221개는 metadata/recovered.json에 등록했다. 최초 파일럿과 본실험 코드는 각 시드로 두 번 생성해 데이터프레임 동일성을 확인한 뒤 저장하도록 되어 있다. 재개 후에는 기존 실험 전체를 다시 실행하지 않고 생성 코드·로그·기존 해시·저장 행을 대조했다. 추가 이력은 동일 시드 2회 일치, F8은 3개 시드 각각 2회 일치와 저장 후 재대조를 수행했다. 다른 실행 환경에서의 Parquet 바이너리 일치까지 보증하지 않는다.

기존 logs/audit.log의 age 누락과 logs/supplement.log의 대조 분기 정렬 오류는 각각 audit2.log와 supplement2.log에서 수정 확인했다. 무개입 대조에서는 바뀐 정렬 순서 대신 원 요청 키로 라벨을 고정했다. plots.log의 글꼴 경고 후 plots2.log에서 그림 20개 출력을 확인했다. 복구 후 추가된 최초 검사 오류와 재검사 로그도 보존한다.

아래는 phase3 폴더에서 기존 ai-server 가상환경 Python으로 실행할 순서다. 원본 전체 재생성용 g1.py, g2.py, audit.py, plots.py는 보존 폴더에서 다시 실행하지 않는다. 복구 스크립트는 기존 추가 산출물이 있으면 비교하며 덮어쓰지 않는다.

```powershell
$p = '../../../ai-server/.venv/Scripts/python.exe'
foreach ($task in 'recovery.py','rare.py','validation.py','recovery_plots.py') {
    & $p -B -X utf8 $task
    if ($LASTEXITCODE -ne 0) { throw $task }
}
& $p -B -X utf8 package_phase3.py --verify
```

기존 학습 결과·실험 재실행과 달리 위 복구 검증은 phase3 내부 데이터만 사용한다. 백업 ZIP은 phase3를 루트로 풀고 외부 보관 ZIP과 .sha256 파일은 exports에 두어 검증한다. ZIP에는 원본 합성 거래, 코드, 설정, 검증 기록, 그림과 내부 파일 지문이 포함되고 ZIP 자체 및 외부 검증 증명은 순환 참조를 피하기 위해 별도 보관한다.
