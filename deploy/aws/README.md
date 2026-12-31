# AWS 배포 ( 12-26 , CloudFormation 스택 하나 )

> **2026-12-29 배포 종료** : 발표가 끝나 `fink` · `fink-app` 스택과 S3 버킷 , RDS 스냅샷을 모두 지웠다 . 직원 주소 , 고객 앱 주소 , 앱 내려받기 QR 은 열리지 않는다 .
> 아래는 다시 배포할 때 쓰는 순서다 . 새로 만들면 주소가 바뀌므로 회원 앱은 다시 빌드하고 , 직원 웹의 앱 내려받기 주소 ( `AppDownload.jsx` ) 와 QR ( `app-qr.svg` ) 도 바꾼다 .

발표 2-1 구조를 서울 리전에 한 번에 만드는 템플릿과 서버 설치 · 업데이트 스크립트다.
비밀 값 , DB 덤프 , jar · 모델 같은 빌드 결과물은 저장소에 넣지 않는다 ( 저장소 밖 `kit\` 폴더에 모아 S3 로 올린다 ).

| 파일 | 하는 일 |
| --- | --- |
| `fink-stack.yaml` | VPC , EC2 3대 , RDS 2개 ( PostgreSQL 17 ) , ElastiCache ( TLS + 비밀번호 ) , EFS , S3 3개 , CloudFront . 모든 자원 태그 `Project=fink` |
| `bootstrap/serverN.sh` | EC2 가 처음 켜질 때 S3 `kit/READY` 를 기다렸다가 설치하고 서버를 켠다 ( 진행은 S3 `state/logs/` ) |
| `bootstrap/update-serverN.sh` | 배포 뒤 최신본으로 바꾸기 ( 서버에서 `sudo fink-update` ) |
| `bootstrap/web-cert.sh` | 직원 주소 인증서를 Let's Encrypt 로 바꾸고 자동 갱신 켜기 ( 서버1 에서 root 로 한 번 , 처음 켜질 때는 자체 인증서라 서버1 을 새로 만들면 다시 실행 , `test` 를 붙이면 시험 발급만 ) |
| `server1/` `server2/` | 배포용 설정 `serverN.properties` ( kit 에는 `application.properties` 이름으로 넣는다 , 값은 환경변수 , 비밀 값 없음 ) , 서버1 Nginx ( 도메인 없는 판 ) |
| `server3/requirements-lock.txt` | 로컬에서 시험한 서버3 라이브러리 판 |
| `make-secrets.py` | 비밀 값 파일과 스택 매개변수 4개 만들기 ( 값은 화면에 안 찍음 ) |
| `dump-dbs.ps1` | 로컬 DB 두 개를 SQL 묶음으로 받기 ( 서버1 이 RDS 로 되살린다 ) |
| `build-update.ps1` | 배포 뒤 바뀐 부분만 다시 빌드 |

## 구조 ( 도메인 없이 )

- 직원 : `https://서버1 탄력적 IP` → 서버1 Nginx 가 PC 인증서를 직접 확인 ( Let's Encrypt IP 인증서 , 크롬 경고 없음 )
- 체험 ( 마스터 ) 계정 : `server1.env` 의 `DEMO_EMPLOYEE_NO` ( 사번 , 쉼표로 여러 개 ) · `DEMO_END_TIME` ( 예 : `2027-01-02T23:59` ) 을 적으면 문자 · PC 인증서 없이 로그인 , 하나라도 비면 꺼짐 . PC 등록 · 해지는 막혀 있다 . 마이너스통장 심사도 기본은 막혀 있고 `CREDIT_DEMO_REVIEW=true` 를 적으면 체험 기간 안에서만 열린다
- 고객 앱 : CloudFront 기본 주소 → 서버1 80번 ( 비밀 머리글 `X-Fink-Origin` 이 맞을 때만 , 고객 API 두 갈래만 )
- 서버2 : 프라이빗 서브넷 , 인터넷 없음 ( S3 게이트웨이로 패키지 · 묶음 , Session Manager 엔드포인트로 접속 )
- 서버1 · 서버3 소명 서류 : EFS 공유 ( 소명 서류 S3 코드가 들어오면 바꾼다 )
- Redis : ElastiCache 0번 DB = 원장 큐 · 인증번호 , 1번 DB = AI 작업
- 도메인을 사면 `deploy/nginx/server1.conf` ( 직원 주소 · origin 주소 ) 로 바꾼다

## kit 만들기 ( 저장소 밖 , 예 : `C:\BANK\deploy-kit\kit` )

```
kit/
  bootstrap/    ← 이 폴더의 bootstrap/*.sh
  server1/      ← external-server.jar ( gradlew bootJar ) , application.properties ( = server1/server1.properties ) , nginx-fink.conf ,
                   staff-web/ ( VITE_SERVER_LOGIN=true · VITE_SERVER_MARKET=true 로 빌드 , QR 아래 체험용 번호는 VITE_APP_PIN · VITE_APP_ACCOUNT_PASSWORD ) ,
                   rule-account.sql ( deploy/ ) , rule_chunk.sql ( external-server/.../db/ )
  server2/      ← internal-server.jar , application.properties ( = server2/server2.properties )
  server3/      ← ai-server.tar.gz ( .venv · .env 빼고 모델 파일 포함 , git 에 없는 market/model · rule/model ) , requirements-lock.txt
  db/           ← dump-dbs.ps1 결과 ( fink_service.sql.gz , fink_ledger.sql.gz )
  secrets/      ← make-secrets.py 결과 ( server1~3.env , db-admin.env , origin-secret.conf , pc-ca.crt · key )
```

## 순서

1. CloudFormation → 스택 생성 → `fink-stack.yaml` , 매개변수 4개 ( make-secrets.py 가 만든 `aws-params.txt` ) , 태그 `Project=fink` , 롤백 비활성화 , IAM 승인
2. 1~2분 뒤 생기는 S3 `fink-deploy-계정번호` 에 `kit` 폴더를 통째로 올리고 , 마지막에 `kit/READY` 올리기
3. 약 20분 뒤 S3 `state/` 에 `server1-ok` · `server2-ok` · `server3-ok` . 스택 출력에서 `StaffUrl` , `CustomerApiUrl` , `Server1Ip`
4. 솔라피 허용 IP 에 `Server1Ip` 추가 , 회원 앱은 `flutter build apk --release --dart-define=API_URL=CustomerApiUrl`

## 겪은 것 ( 12-26 서울 )

- c7i-flex.large 는 ap-northeast-2a 에 없다 ( 2b · 2d ) → 서버1 은 PublicSubnetB
- m7i-flex.large 는 2b 에 없다 → 서버3 은 PublicSubnetA
- 롤백을 끈 스택은 교체가 필요한 업데이트 ( 서브넷 바꾸기 등 ) 를 못 한다
- 처음 켜질 때 ( cloud-init ) HOME 이 없어서 ollama 가 멈췄다 → `common.sh` 에서 `export HOME`
- 진행 확인은 콘솔 CloudShell 에서 `aws s3 cp s3://fink-deploy-계정번호/state/logs/server1.log -`

## 배포 뒤 최신본으로

1. 저장소를 최신으로 하고 시험을 돌린다
2. `build-update.ps1 server1 web` ( server1 · server2 · web · server3 · all )
3. 결과 `update\kit\` 의 파일을 S3 `kit/` 의 같은 자리에 덮어쓰기
4. 그 서버에서 ( EC2 → 연결 → Session Manager ) `sudo fink-update` , 안 켜지면 전 jar 로 되돌린다

## 지우기

1. S3 버킷 3개 ( fink-deploy , fink-idcard , fink-explanation ) 비우기
2. CloudFormation `fink` 스택 삭제
3. CloudFormation 이 만든 템플릿 버킷 `cf-templates-…` 도 비우고 삭제 , 태그 편집기에서 `Project=fink` 남은 것 확인
