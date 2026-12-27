# 샘플 소명 서류 넣기

샘플 데이터(`init2.sql`)의 소명 서류는 `storage_key`가 `fixtures/fds/...`인 이름뿐이라 실제 파일이 없다.
그래서 내려받기는 404, AI 분석은 `ValidationError`로 끝난다.
이 폴더는 거래 내용에 맞는 테스트용 PDF를 만들어 EFS에 넣고, `evidence.storage_key`를 그 파일로 바꾼다.
애플리케이션 코드와 검사 규칙은 바꾸지 않는다.

## 저장 규칙 (서버 코드와 같음)

- `storage_key`는 `explanation/<UUID>` (소문자 UUID v4)
- 실제 파일은 `/srv/fink/explanation-files/<UUID>` (확장자 없음, 소유자 fink, 권한 644)
- 서버1과 서버3이 같은 EFS를 본다

## 파일

| 파일 | 하는 일 |
|---|---|
| `export_targets.sql` | 계정에 배정된 "소명도착" 소명과 거래 정보를 뽑는다 (DB1, 읽기만) |
| `export_names.sql` | 계좌 주인 이름을 뽑는다 (DB2, 읽기만, 가상 회원) |
| `generate_sample_pdfs.py` | PDF, `mapping.csv`, `SHA256SUMS`를 만든다 |
| `mapping.csv` | 2026-12-27에 넣은 서류 930개의 파일 번호, 상황, 바꾸기 전후 위치 |
| `install_files.sh` | EFS에 넣기, 읽기 확인, DB 백업과 반영, 치우기 |
| `update_evidence.sql` | `storage_key`만 한 트랜잭션으로 바꾼다 |
| `rollback.sql` | `storage_key`를 원래 값으로 되돌린다 |

## 상황 네 가지

계정마다 최신 소명부터 10건 단위로 섞는다. 어느 소명이 무엇인지는 `mapping.csv`의 `scenario`에 있다.

| 상황 | 10건 중 | 서류 내용 |
|---|---|---|
| 정상 | 6 | 금액, 일시, 수취 계좌, 목적이 모두 거래와 같음 |
| 금액불일치 | 1 | 계약서 금액이 이체 금액보다 적음 |
| 계좌불일치 | 1 | 계약서의 대금 계좌가 실제 수취 계좌와 다름 |
| 증빙불충분 | 2 | 계약서에 금액, 계좌, 계약일, 서명이 없음 |

## 순서

1. 대상과 이름을 뽑는다.

   ```bash
   psql -d fink_service -v staff="'TEST-002','MASTER-001'" -f export_targets.sql > targets.csv
   psql -d fink_ledger -f export_names.sql > names.csv
   ```

2. 윈도우 PC에서 PDF를 만든다. Edge의 인쇄 기능을 쓰므로 따로 설치할 것이 없다.
   끊겨도 다시 실행하면 이어서 만들고, 이미 정한 UUID는 바뀌지 않는다.

   ```powershell
   python -X utf8 generate_sample_pdfs.py targets.csv names.csv out
   ```

3. `out/`의 `files/`, `mapping.csv`, `SHA256SUMS`와 이 폴더의 `install_files.sh`, SQL 두 개를 한 폴더에 모아 서버1에 둔다.
4. root로 차례대로 실행한다.

   ```bash
   bash install_files.sh plan    # 서버1: 바뀔 것만 보기 (전부 취소됨)
   bash install_files.sh files   # 서버1: EFS에 넣기
   bash install_files.sh check   # 서버3: 같은 파일이 읽히는지 확인 (SHA256SUMS만 있으면 됨)
   bash install_files.sh db      # 서버1: 백업하고 DB 바꾸기
   ```

같은 명령을 여러 번 실행해도 파일과 데이터가 중복되지 않는다. DB 백업은 서버1 `/root/fink/sample-evidence/`에 남는다.

## 되돌리기

```bash
bash /root/fink/sample-evidence/install_files.sh undo    # 서버1: DB 위치를 원래대로 돌리고, 이번에 넣은 파일을 지움
```

2026-12-27 작업에 쓴 스크립트, `mapping.csv`, DB 백업은 서버1 `/root/fink/sample-evidence/`에 남겨 두었다.
