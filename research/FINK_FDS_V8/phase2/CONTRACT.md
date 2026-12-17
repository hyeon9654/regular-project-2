# P2.1 · 연구 계약

이 폴더는 사전 설계만 담는다. 기존 독립 Test와 운영 DB는 사용하지 않는다. 기존 연구·모델·임계값을 읽기 전용 기준으로 둔다. G1·G2 데이터와 신규 모델은 존재하지 않는다.

## 경계

- [생성](config/generators.json), [평가](config/validation.json), [프로필](config/profile.json)의 값은 미래 연구 가설이다. [이력 집계](config/history.json)만 동결 개발 파일의 관측 결과다. 실험 역할은 해당 JSON의 영문 이름으로 식별한다. update는 비교 기간에 별도로 동작하는 학습 전용 역할이며 난수 키에 update를 넣는다.
- 관측 레코드는 거래 시각·요청 유형·금액·이체 관계, 조인 키만 허용한다. local_request_time은 기존 시각 그대로, recipient_match는 해당 시점 이전의 수취처 일치 여부다. 실제 DB 추가 열이 아니다. 식별자는 연결·분할에만 쓴다. 현재 결과·정답·잠재 프로필·생성 키를 입력에서 차단한다. 사건·소명은 상태 갱신 서비스로만 전달하고 시점 검증 후 과거 집계만 사용한다.
- 동일 시각에 발생하거나 도착한 이벤트는 현재 점수에 사용하지 않는다. 워밍업은 관찰 전용이다. 확정 시각과 수신 시각 중 늦은 시각이 거래 시각이나 재학습 마감보다 엄격히 앞서야 한다. 과거 거래 기준 스냅샷의 입력은 사후에 교체하지 않는다.
- 시드·환경·정책·허용 열·임계값 기준 변경은 새 계약 버전으로 기록한다. 계약과 데이터 동결은 별개다. 향후 생성 전 규모·코드·환경 해시를 등록하고 모델 개발 전 행 집합·분할·정답 원장의 해시와 역할 간 교차 검사를 완료해야 한다.

## 재검증

저장소 루트 PowerShell에서 실행한다. 기존 사용자 홈 FINK_FDS_Research/backup/V1/data/fds_prepared.parquet의 warmup·train·validation만 필터링한다. 원본 행·계좌 키는 저장하지 않는다. 소스가 달라지면 기존 집계를 덮어쓰지 않고 실패한다.

```powershell
ai-server/.venv/Scripts/python.exe -B research/FINK_FDS_V8/phase2/audit_history.py
ai-server/.venv/Scripts/python.exe -B research/FINK_FDS_V8/phase2/verify.py
```

verify.py는 문서 링크·계약 지문·설정·관찰 한계를 검사한다. 생성기 동작, 실제 DB 조인, 배포 성능 검증은 포함하지 않는다. PASS는 설계 확인, WARN은 부분적 자료 제약, BLOCKED는 필수 근거 부재, FAIL은 검증 불일치다.
