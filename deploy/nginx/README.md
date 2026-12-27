# 서버1 Nginx 배포 ( 방법 A )

직원은 CloudFront 를 거치지 않고 서버1 Nginx 로 바로 들어온다. Nginx 가 PC 인증서를 직접 확인해야 해서다 ( CloudFront 가 HTTPS 를 먼저 받으면 Nginx 는 인증서를 볼 수 없다 ).
고객 앱만 CloudFront 를 거친다.

| 누가 | 주소 | 가는 길 |
| --- | --- | --- |
| 직원 ( 크롬 ) | `https://__STAFF_DOMAIN__` | 서버1 Nginx ( PC 인증서 확인 ) → 직원 웹 화면 · `/api` · `/csrf` |
| 고객 ( 앱 ) | CloudFront 주소 | CloudFront → `https://__ORIGIN_DOMAIN__` ( 서버1 Nginx ) → `/api/auth/customer/` · `/api/customer/` 만 |

파일

- `server1.conf` : Nginx 설정 ( `/etc/nginx/conf.d/fink-server1.conf` )
- `origin-secret.conf.example` : CloudFront 비밀 머리글 확인 틀 ( `/etc/fink/nginx-origin-secret.conf` )
- `local.conf` : 이 PC( Windows )에서 시험할 때 쓰던 설정

## 1. 주소( DNS )

- `__STAFF_DOMAIN__` ( 예 : staff.도메인 ) → 서버1 탄력적 IP ( A 레코드 )
- `__ORIGIN_DOMAIN__` ( 예 : origin.도메인 ) → 서버1 탄력적 IP ( A 레코드 ) , 사람은 쓰지 않고 CloudFront 만 쓴다

## 2. 서버1 EC2 에 놓기

```bash
sudo mkdir -p /etc/fink /var/www/fink-staff /var/www/certbot
sudo cp server1.conf /etc/nginx/conf.d/fink-server1.conf
sudo sed -i 's/__STAFF_DOMAIN__/staff.도메인/g; s/__ORIGIN_DOMAIN__/origin.도메인/g' /etc/nginx/conf.d/fink-server1.conf

# 서버 인증서 ( Nginx 를 켜기 전에 받는다 , 갱신 때는 Nginx 를 잠깐 멈췄다 다시 켠다 )
sudo certbot certonly --standalone -d staff.도메인 --pre-hook "systemctl stop nginx" --post-hook "systemctl start nginx"
sudo certbot certonly --standalone -d origin.도메인 --pre-hook "systemctl stop nginx" --post-hook "systemctl start nginx"

# 직원 PC 인증서 CA 의 공개 인증서 ( 서버1 pc.ca.cert-file 과 같은 CA , ca.key 는 Nginx 에 두지 않는다 )
sudo cp ca.crt /etc/fink/pc-ca.crt

# CloudFront 비밀 머리글 ( 값은 openssl rand -hex 32 , 4번 CloudFront 설정과 같은 값 )
sudo cp origin-secret.conf.example /etc/fink/nginx-origin-secret.conf
sudo nano /etc/fink/nginx-origin-secret.conf
sudo chmod 600 /etc/fink/nginx-origin-secret.conf

sudo nginx -t && sudo systemctl reload nginx
```

## 3. 화면과 앱 빌드

직원 웹 ( `front/staff-web` ) : 서버 연결 스위치를 켜고 빌드해야 한다 ( `.env.local` 은 git 에 없어서 빌드에 안 들어갈 수 있음 )

```bash
printf 'VITE_SERVER_LOGIN=true\nVITE_SERVER_MARKET=true\n' > .env.production.local
npm ci && npm run build
scp -r dist/* ec2-user@서버1:/var/www/fink-staff/     # 사용자 이름은 EC2 이미지에 맞게
```

회원 앱 ( `front/member-app` ) : `flutter build apk --release --dart-define=API_URL=https://CloudFront주소`

## 4. CloudFront ( 고객 앱 )

- 원본 : `__ORIGIN_DOMAIN__` , 프로토콜 HTTPS 만 , 포트 443 , 최소 TLS 1.2
- 원본 사용자 지정 머리글 : `X-Fink-Origin` = 2번에서 만든 값
- 원본 응답 시간 : 60초 ( 60초 넘게는 한도 늘리기 신청이 필요 )
- 동작( 경로 `/api/*` ) : 허용 메서드 전부 ( GET · HEAD · OPTIONS · PUT · POST · PATCH · DELETE ) , 뷰어 프로토콜 HTTP → HTTPS 로 , 캐시 정책 `CachingDisabled` , 원본 요청 정책 `AllViewerExceptHostHeader` ( 이래야 회원 토큰 Authorization 머리글이 서버1 까지 간다 )

## 5. 보안그룹 ( 서버1 )

| 포트 | 여는 곳 | 까닭 |
| --- | --- | --- |
| 443 | 0.0.0.0/0 | 직원 주소 , CloudFront ( 고객 주소는 비밀 머리글로 막음 ) |
| 80 | 0.0.0.0/0 | 인증서 받기 , https 로 넘기기 |
| 22 | 팀원 IP 만 | 접속 |
| 8080 · 3000 | 열지 않음 | 서버1 스프링 , Grafana ( 보려면 `ssh -L 3000:127.0.0.1:3000 서버1` ) |

서버1 설정도 같이 본다 : `pc.check-on=true` , `pc.ca.cert-file` · `pc.ca.key-file` , `jwt.cookie-secure=true` , 가능하면 `server.address=127.0.0.1` ( 8080 을 EC2 안에서만 열기 )

## 6. 배포 뒤 확인

```bash
curl -sI https://staff.도메인/                                     # 200 , 직원 웹
curl -s  https://staff.도메인/api/auth/staff/pc                    # {"name":null,"state":"인증서 없음"}
curl -s  -H "X-Pc-Verify: SUCCESS" https://staff.도메인/api/auth/staff/pc    # 인증서 없음 ( 가짜 머리글은 덮어씀 )
curl -s  -o /dev/null -w "%{http_code}\n" https://origin.도메인/api/customer/me   # 403 ( CloudFront 를 안 거침 )
curl -s  -o /dev/null -w "%{http_code}\n" https://CloudFront주소/api/auth/staff/pc  # 404 ( 고객 쪽으로는 직원 API 못 들어옴 )
```

등록한 직원 PC 의 크롬에서 `https://staff.도메인/api/auth/staff/pc` 를 열면 인증서 선택 창이 뜨고 `"state":"등록"` 이 나와야 한다.
PC 인증서는 `scripts/make-pc-cert.ps1` 을 **보통 PowerShell 창**에서 만든다 ( 다른 프로그램 안의 터미널에서 만들면 TPM 키 파일이 그 프로그램 전용 폴더로 들어가 크롬이 키를 못 찾는 일이 있었음 ).
