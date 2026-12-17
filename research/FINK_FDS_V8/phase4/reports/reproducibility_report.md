# 실행과 검증

Phase 3 P3.2 ZIP SHA-256은 f27ef92594ded7ee079db082d5a9e8a2c6a86f54b6a3869b16d03ace8bb98f23이다. setup4.py에서 CRC와 목록, 데이터 82개 지문을 확인했다. 원본 P3.2와 V2 설정은 별도 의존 자료다. Python 3.12.10과 라이브러리 버전은 config/source.json에 있다. 동일한 상대 경로를 갖춘 별도 복사본의 phase4에서 다음 순서로 실행한다. 원본 산출물 보존을 위해 새 복사본에서만 재생성한다.

~~~powershell
$env:OMP_NUM_THREADS='2'
$env:OPENBLAS_NUM_THREADS='1'
$env:MPLCONFIGDIR=(Resolve-Path logs).Path
$p='../../../ai-server/.venv/Scripts/python.exe'
foreach ($job in @('setup4.py','prepare.py g1 thin old recent base long','guard.py','train.py','calibrate.py','prepare.py pilot42 pilot77 pilot202 stress F8','external.py','profile_run.py','supplement.py','plot4.py','diagnostics.py','summary.py','tests/verify4.py')) {
  $parts=$job.Split(' ')
  & $p -B -X utf8 -u @parts
  if ($LASTEXITCODE) {throw $job}
}
~~~

시간순 직전 상태를 미리 계산하고 배치로 점수를 산출했다. guard2.log는 40계좌 3,506행의 시점 검사 결과다. 장기 모델 120개의 앞부분 점수도 점검했다. summary2.log는 7후보 × 학습 시드 3 × 생성 시드 3 결과와 저장 점수 재계산을 확인한다. 계좌 부트스트랩은 생성 시드 내 짝지은 1,000회 복원추출, 난수 8101, 학습 시드 42 조건부다. 다른 생성기의 불확실성은 포함하지 않는다.

첫 검사에서 현재 금액 비율을 불변 열로 오인한 조건을 고쳤고 보조 분석의 중복 인자 n을 prior_n으로 분리했다. U의 0.4999999999999999를 처리하려고 ROC 검사 절대오차를 1e-14로 설정했다. 기본과 장기 목표 자료형이 달라 0·1 검사 후 int8로 맞춰 요청·역할·라벨 전수 일치를 확인했다. 초기 실패 로그와 수정 후 로그를 모두 남겼다.

기존 백업 검사는 python package_phase4.py --verify로 수행한다. 새 결과는 exports가 비어 있는 복사본에서 python package_phase4.py로 묶는다. 시간 측정과 ZIP 바이트는 실행 환경에 따라 달라질 수 있다.

쉽게 말하면 같은 문제를 같은 순서로 풀었는지와 저장한 답을 다시 계산해도 같은지를 확인했다.
