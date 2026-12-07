# Fink! 회원 앱

회원 앱 47화면(M1-M47)을 Flutter로 만든 것입니다. 계좌 개설에 정보 확인(M12-1)을 더하고 간편비밀번호 확인(M17)을 뺐고, 입금·출금·이체 계좌 비밀번호(M24-1, M27-1, M33-1)를 더해 지금은 50화면입니다.
원본 화면은 `C:\BANK\design\final\screens`의 HTML입니다. 정보 확인(M12-1)과 8단계로 바뀐 계좌 개설(M11-M18, M17 없음)은 12월 4일에 원본 HTML에도 넣었습니다. 홈(M19)의 계좌 개설과 입금·출금·이체 계좌 비밀번호(M24-1, M27-1, M33-1)도 원본 HTML에 같이 넣었습니다. Figma는 아직 예전 그대로입니다.

2026-12-03에 Flutter 3.50.1로 확인했습니다.

- `flutter analyze` 지적 없음, `flutter test` 47화면 통과
- 버튼과 이동(로그인, 가입, 개설, 입금, 출금, 이체, 동결, 소명, 재소명)을 눌러 보는 시험 통과
- 원본 화면과 글자 자리 비교: 2px 안쪽
- 폭 360-412, 글자 크기 1.5배까지 넘침 없음

2026-12-04에 실제 안드로이드 휴대폰(안드로이드 17, 어두운 모드, 글자 1.08배)에서 켜 보았습니다.

- 간편비밀번호 로그인, 홈, 거래 내역, 이체 4단계와 완료, 이체 거절, 계좌 상태, 소명서류 제출, 소명 절차, 정지된 홈, 아이디 로그인, 본인인증 화면이 원본과 같은 구성으로 나옴
- 자판이 올라와도 넘치지 않고, 아래 버튼은 자판 바로 위에 붙음
- 휴대폰에서 보고 고친 것: 아이디 로그인에서 자판이 뜨면 회원가입 안내를 숨김, 여러 칸 화면에서 자판의 다음 키로 아래 칸 이동, 맨 아래 버튼 줄을 화면 바탕색으로, 어두운 모드에서도 밝은 시작 화면

같은 날 계좌 개설을 요구대로 바꿨습니다.

- 차례(8단계): 상품 안내, 약관, 정보 확인(M12-1, 새 화면), 신분증 촬영, 신분증 정보 확인, 얼굴 촬영, 계좌 비밀번호 4자리, 개설 완료
- 계좌 비밀번호는 출금과 이체할 때 쓰는 비밀번호입니다. 두 번 같게 넣으면 바로 계좌를 엽니다. 그 뒤에 있던 간편비밀번호 확인(M17)은 사용자 요청으로 뺐습니다(간편비밀번호는 로그인에만 씀)
- 정보 확인: 이름과 휴대폰 번호를 적으면 서버1이 로그인한 회원과 같은지 봅니다
- 신분증: 앱이 뒤 카메라로 찍어 서버1에 보내면 서버3이 주민등록증인지 운전면허증인지 가리고 글자를 읽습니다(DB 설계대로). 종류는 사람이 고르지 않습니다
  - 주민등록증: 이름, 생년월일, 주민등록번호를 봅니다. 주민등록번호는 앞 7자리만 받습니다
  - 운전면허증: 위에 더해 발급일자를 봅니다
  - 이름이 정보 확인에서 적은 것과 다르거나, 주민등록번호 앞자리가 생년월일과 다르거나, 운전면허증의 발급일자가 없거나, 서버가 가입 정보와 다르다고 하면 맞아요 버튼이 꺼집니다
- 입금하기, 출금하기, 이체하기를 누르면 계좌 비밀번호 4자리를 묻습니다(M24-1, M27-1, M33-1, 같은 화면 password_check를 씀). 틀리면 그 화면에서 다시 입력하고, 맞으면 입금, 출금, 이체 요청을 보냅니다. M33의 거래 비밀번호 자리는 뺐습니다
- 홈(M19) 인사말 오른쪽에 계좌 개설을 넣어, 로그인한 채로 통장을 더 만들 수 있게 했습니다. 계좌가 정지된 홈(M42)에는 두지 않았습니다
- 얼굴: 앞 카메라로 찍어 서버1에 보내 보관합니다. 앱에서 신분증 사진과 비교하지는 않습니다
- 찍은 사진은 서버1에 보낸 뒤 휴대폰에서 바로 지웁니다. 신분증 사진에는 주민등록번호가 다 보이기 때문입니다
- 실제 휴대폰에서 회원가입부터 개설 완료까지 눌러 보았습니다. 이름이 다를 때와 같을 때, 생년월일 비밀번호 거절, 사진이 지워지는지, 앱을 나갔다 와도 카메라가 다시 켜지는지 확인했습니다
- `flutter analyze` 지적 없음, `flutter test` 63개 통과(50화면, M14 세 경우, M16에서 개설, 홈의 계좌 개설 두 개, 계좌 비밀번호 네 개, 신분증 확인 5개)

2026-12-05에 크롬에서도 켜 보았습니다(Flutter 웹).

- 팀원이 에뮬레이터나 휴대폰 없이 볼 수 있게 web 폴더와 `web_dev_config.yaml`을 더했습니다
- 간편비밀번호 로그인, 홈, 계좌 개설 8단계, 입금과 계좌 비밀번호(0000이면 다시 입력)를 눌러 보았습니다
- 카메라를 켜지 못하면(PC에 카메라가 없거나 권한을 막음) 예시 상태에서는 촬영을 누르면 넘어가게 했습니다
- 크롬에서 `/api`로 보낸 요청이 8080으로 넘어가는 것을 확인했습니다
- `flutter analyze` 지적 없음, `flutter test` 63개 통과

## 크롬에서 켜는 법

에뮬레이터나 휴대폰 없이 크롬에서 봅니다. Flutter 3.47 이상과 크롬만 있으면 되고, 안드로이드 스튜디오는 없어도 됩니다.
Flutter 설치는 [front 폴더의 README](../README.md)에 적었습니다. 이 폴더에서 차례로 실행합니다.

```powershell
flutter pub get
```

```powershell
flutter run -d chrome
```

- 새 크롬 창에 `http://localhost:4000`으로 열립니다. 처음에는 30초쯤 걸립니다.
- 크롬에서 F12를 누르고 Ctrl+Shift+M을 누른 뒤, 위쪽 크기 칸에 412와 915를 넣으면 휴대폰 크기로 보입니다. 그냥 보면 화면이 옆으로 늘어납니다.
- 새로고침(F5)하면 첫 화면으로 돌아가고, 예시 값도 처음으로 돌아갑니다.
- 브라우저의 뒤로 가기는 휴대폰의 뒤로 가기처럼 앞 화면으로 갑니다.
- 코드를 고친 뒤 터미널에서 r을 누르면 바로 바뀝니다. 바뀌지 않으면 R(처음부터 다시)을 누릅니다. 끌 때는 q를 누릅니다.
- 쓰던 크롬으로 열고 싶으면 `flutter run -d web-server`를 하고 `http://localhost:4000`을 엽니다.
- 처음 화면에서 한글 몇 글자가 잠깐 네모로 보였다가 바뀝니다. 크롬판이 한글 글꼴을 따로 불러오는 동안입니다.
- 포트(4000)와 서버1로 넘기는 설정은 `web_dev_config.yaml`에 있습니다.

크롬에서 휴대폰과 다른 점

- 신분증과 얼굴 촬영(M13, M15)은 PC 카메라를 씁니다. 카메라가 있으면 크롬이 권한을 묻습니다. 카메라가 없거나 권한을 막으면, 예시 상태에서는 촬영을 누르면 넘어갑니다.
- 사진 보내기는 휴대폰 안의 파일 위치로 보내는 방식이라, 크롬에서는 서버에 사진을 보낼 수 없습니다. 사진 API는 휴대폰으로 확인합니다.

## 휴대폰에서 켜는 법

안드로이드 7 이상 휴대폰을 케이블로 PC에 연결해서 켭니다. 아이폰은 윈도우에서 켤 수 없습니다.
Flutter 3.47 이상과 안드로이드 스튜디오가 필요하고, android 폴더는 들어 있습니다.
Flutter를 PATH에 넣지 않았다면 아래 명령의 `flutter` 자리에 `& "Flutter 폴더\bin\flutter.bat"`처럼 전체 경로를 씁니다.

### 처음 한 번

1. 안드로이드 스튜디오를 설치하고, 처음 켤 때 Standard를 고릅니다.
2. 첫 화면의 More Actions에서 SDK Manager를 열고 아래를 체크한 뒤 Apply를 누릅니다.
   - SDK Platforms 탭: Android 16.0 가운데 API Level이 36.0인 줄 하나만 (36.1, 36.0-ext18, 36.0-ext19는 쓰지 않음)
   - SDK Tools 탭: Android SDK Build-Tools, Android SDK Command-line Tools, Android SDK Platform-Tools
   - 이미 체크된 것은 그대로 둡니다. 체크를 풀고 Apply를 누르면 지워집니다.
3. 라이선스를 읽고 동의합니다.

```powershell
flutter doctor --android-licenses
```

4. 휴대폰에서 개발자 옵션을 켭니다. 삼성은 설정, 휴대전화 정보, 소프트웨어 정보 차례로 들어가 빌드번호를 일곱 번 누릅니다.
5. 설정 맨 아래의 개발자 옵션에서 USB 디버깅을 켭니다.
6. 케이블로 PC에 연결하고, 휴대폰에 뜨는 창에서 허용을 누릅니다.

### 켤 때

이 폴더에서 차례로 실행합니다.

```powershell
flutter devices
```

```powershell
flutter run
```

- `flutter devices`에 휴대폰 이름이 보이면 `flutter run`을 합니다.
- 처음 켤 때는 Gradle, NDK, Flutter 안드로이드 부품을 저절로 받습니다. 크기를 확인한 것만 1.2GB이고, 이 PC에서는 10분쯤 걸렸습니다.
- camera 패키지를 붙인 뒤 처음 만들 때는 CameraX 라이브러리(약 9MB)와, 카메라 패키지가 따로 적어 둔 빌드 도구(안드로이드 Gradle 플러그인 8.13.1, Kotlin 2.3.0 등 약 210MB)를 더 받습니다.
- 신분증 촬영 화면을 처음 열면 카메라 권한 창이 뜹니다. 휴대폰에서 앱 사용 중에만 허용을 누릅니다.
- 코드를 고친 뒤 `flutter run` 창에서 r을 누르면 휴대폰 화면이 바로 바뀝니다.
- 휴대폰에는 Fink!라는 이름으로 설치됩니다. 아이콘은 Flutter 기본 그림입니다.
- Flutter가 3.47보다 옛 버전이면 `lib/common/ui.dart`의 설명대로 두 줄을 바꿉니다.
- 화면이 잘 열리는지 한 번에 보려면 `flutter test`를 합니다. 50화면을 하나씩 열어 봅니다.

### 휴대폰이 보이지 않을 때

| 모습 | 할 일 |
|---|---|
| USB 디버깅을 켤 수 없음 (삼성) | 설정, 보안 및 개인정보 보호의 보안 위험 자동 차단 때문일 수 있습니다. 잠시 껐으면 확인이 끝난 뒤 다시 켭니다 |
| 목록에 휴대폰이 없음 | 허용 창을 눌렀는지, 충전만 되는 케이블이 아닌지 봅니다. 삼성은 삼성 USB 드라이버를 설치합니다 |
| 케이블로 안 됨 | 안드로이드 11 이상은 같은 와이파이에서 무선 디버깅으로 연결합니다. 안드로이드 스튜디오의 Pair Devices Using Wi-Fi를 씁니다 |
| 빌드가 `did not install NDK 28.2.13676358`으로 멈춤 | Command-line Tools 24.0의 sdkmanager가 NDK 이름을 잘라 읽어서 생깁니다. SDK Manager의 SDK Tools 탭에서 Show Package Details를 켜고 NDK (Side by side)의 28.2.13676358을 체크해 설치한 뒤 다시 켭니다 |

## 글꼴

IBM Plex Sans KR 파일 네 개(Regular, Medium, SemiBold, Bold)를 `assets/fonts`에 넣고
`pubspec.yaml` 아래쪽 fonts 줄의 `#`을 지웁니다. 넣지 않으면 휴대폰 기본 글꼴로 보입니다.

## 예시로 보는 법

지금은 서버에 요청하지 않고 `lib/data/sample.dart`의 예시 값을 씁니다. 앱을 다시 켜면 처음으로 돌아갑니다.
홈(M19)과 계좌 정지 안내(M42) 머리글의 로그아웃을 누르면 첫 화면(M1)으로 돌아갑니다. 원본 화면에는 없어서 알림 종 왼쪽에 더했습니다.

| 보고 싶은 것 | 하는 일 |
|---|---|
| 홈 | 첫 화면에서 아무 숫자 6자리 |
| 회원가입과 계좌 개설 | 아이디로 로그인, 회원가입 차례로 누르기. 가입 완료의 시작하기를 누르면 계좌 개설 1/8로 갑니다 |
| 로그인한 채로 계좌 개설 | 홈(M19) 인사말 오른쪽의 계좌 개설. 8/8에서 홈으로 가면 새 통장(110-702-1182..)이 한 줄 더 보입니다 |
| 신분증 정보 확인 (M14) | 정보 확인(M12-1)에 아무 이름이나 적기. 예시 상태에서는 무엇을 찍어도 정보 확인에 적은 이름의 주민등록증을 읽었다고 봐서 늘 가입 정보와 일치로 나옵니다 |
| 신분증 정보가 다를 때 (M14) | 휴대폰과 크롬에서는 볼 수 없습니다. `flutter test`의 M14 시험(이름이 다르고 발급일자를 못 읽음)으로 확인합니다 |
| 잔액 부족 (M29, M36) | 출금이나 이체에서 잔액보다 큰 금액 |
| 계좌 비밀번호가 틀릴 때 (M24-1, M27-1, M33-1) | 입금하기, 출금하기, 이체하기 다음에 0000. 다른 네 자리는 맞다고 봅니다 |
| 없는 계좌 (M37) | 받는 계좌에 110-999-000000 |
| 같은 계좌 (M38) | 받는 계좌에 110-234-567890 |
| 이체 거절과 동결 (M35, M39-M47) | 받는 계좌에 110-427-306918 |
| 소명 거부와 재소명 (M46, M47) | 소명서류를 낸 뒤 아래 메뉴의 서류를 다시 열기 |

## 화면과 파일

`lib/screens` 아래에 있습니다.

| 화면 | 파일 |
|---|---|
| M1 간편비밀번호 로그인 | login/pin_login.dart |
| M2 아이디 로그인 | login/id_login.dart |
| M3 본인인증 | login/verify.dart |
| M4-M10 회원가입 | signup/signup_terms, info, account, phone, otp, pin, done |
| M11-M16, M12-1, M18 계좌 개설 | account/open_product, terms, info(M12-1 정보 확인), id_photo, id_check, face, password, done |
| M19 홈 | home/home.dart |
| M20 계좌 상세 | home/account_detail.dart |
| M21 거래 내역 | home/deal_list.dart |
| M22 거래 상세 | home/deal_detail.dart |
| M23-M26 입금 | money/deposit_amount, deposit_check, deposit_result |
| M27-M29 출금 | money/withdraw_amount, withdraw_result |
| M24-1, M27-1, M33-1 계좌 비밀번호 | money/password_check.dart (입금, 출금, 이체가 같이 씀) |
| M30 보내는 계좌 선택 | transfer/transfer_from.dart |
| M31, M37, M38 받는 계좌번호 | transfer/transfer_to.dart |
| M32, M36 이체 금액 | transfer/transfer_amount.dart |
| M33 최종 확인 | transfer/transfer_check.dart |
| M34, M35 이체 결과 | transfer/transfer_result.dart |
| M39 출금·이체 제한 | status/blocked.dart |
| M40 거래 처리중 | status/pending.dart |
| M41 계좌 상태 확인 | status/account_status.dart |
| M42 계좌 정지 안내 | home/frozen_home.dart |
| M43 소명서류 제출 | status/explain_write.dart |
| M44 소명서류 촬영 | status/explain_camera.dart |
| M45, M46 소명 절차와 거부 | status/explain_progress.dart |
| M47 재소명 접수 | status/explain_again.dart |

| 폴더 | 하는 일 |
|---|---|
| lib/api | 서버1에 부탁하는 일 |
| lib/data | 값의 모양(models), 로그인 값(session), 예시 값(sample), 신분증 값 확인(id_check) |
| lib/common | 글자, 색, 버튼, 입력칸, 카메라(camera)처럼 함께 쓰는 조각 |
| lib/screens | 화면 |
| test | 50화면을 열어 보는 확인 코드(widget_test), 신분증 값 확인 시험(id_check_test) |
| android | 안드로이드 휴대폰에 설치할 때 쓰는 파일 (`flutter create`가 만든 기본값에서 앱 이름을 Fink!로, 어두운 모드의 시작 화면을 밝게 바꾸고, 카메라 패키지가 넣는 마이크 권한을 뺌) |
| web | 크롬에서 켤 때 쓰는 파일 (`flutter create --platforms=web`이 만든 기본값에서 탭 이름을 Fink!로 바꿈) |
| web_dev_config.yaml | 크롬에서 켤 때 포트(4000)와, `/api` 요청을 서버1(8080)로 넘기는 설정 |

## 서버1에 붙일 때

1. `lib/api`의 `[경로 미정]`을 정해진 주소로 바꾸고, 받은 값을 `lib/data/models.dart`의 클래스로 바꿔 돌려줍니다.
2. `lib/api/client.dart`의 `isExample`을 `false`로 바꿉니다.
3. 서버1 주소(`client.dart`의 `baseUrl`)는 어디서 켜는지에 따라 다릅니다.
   - 크롬: 빈칸이라 앱 주소(`localhost:4000`)로 보내고, `web_dev_config.yaml`이 `/api`로 시작하는 요청을 서버1(8080)로 넘깁니다. 브라우저에는 같은 주소로 보여서 서버1에 CORS 설정이 없어도 됩니다
   - 에뮬레이터: 지금 적힌 `http://10.0.2.2:8080`을 그대로 씁니다
   - 케이블로 연결한 휴대폰: `adb reverse tcp:8080 tcp:8080`을 한 뒤 `http://localhost:8080`으로 바꿉니다. adb는 SDK의 platform-tools 폴더에 있습니다
4. 설치 파일(release)을 만들 때는 `android/app/src/main/AndroidManifest.xml`에 인터넷 권한을 넣습니다. 지금은 시험용(debug)에만 있습니다.

이미 서버1에 있어서 그대로 쓴 것

- `POST /api/auth/customer/login` 간편비밀번호 로그인
- `POST /api/auth/customer/signup/otp`, `/otp/check` 가입 인증번호
- `POST /api/customer/transfers`, `GET /api/customer/transfers/요청번호` 입금 · 출금 · 이체

팀이 정해야 하는 것

- 가입 값, 기기 등록과 기기 번호 저장, 아이디 로그인, 본인인증, 간편비밀번호 재설정
- 계좌 목록 · 잔액 · 거래 내역, 받는 사람 찾기, 계좌 개설
- 계좌 개설의 정보 확인(이름, 휴대폰 번호), 신분증 사진 보내기, 얼굴 사진 보내기
  - 사진은 `client.upload`로 `photo`라는 이름의 파일 하나를 보냅니다
  - 신분증을 보낸 답으로 앱이 받을 값: 신분증 종류(주민등록증, 운전면허증), 이름, 생년월일(1990.05.14), 주민등록번호 앞 7자리(900514-1******), 발급일자(운전면허증), 가입 정보와 같은지
- 동결 정보, 소명서류 제출 · 진행 · 재소명, 알림
- 로그아웃: 지금은 앱이 기억한 토큰과 회원 정보만 지웁니다(`auth_api.dart`의 logout). 서버에서도 토큰을 바로 막으려면 API를 정합니다
- M24 승인 방식과 번호
- 계좌 비밀번호 확인(M24-1, M27-1, M33-1): 지금은 입금·출금·이체 요청 전에 따로 묻는 자리(`[경로 미정]`, accountId와 password)로 두었습니다. 요청에 같이 보낼지, 몇 번 틀리면 막을지는 팀이 정합니다

## 자리만 둔 곳

- 원본에 화면이 없는 것: 홈의 알림, 약관의 보기, M45의 내용 보기, 비밀번호 찾기 뒤 새 비밀번호
- 카메라(M44)와 파일 고르기(M43, M47): 패키지를 붙일 자리에 주석을 두었습니다. M13, M15에는 camera 패키지를 붙였습니다
- A2 계좌번호는 화면을 따라 110-581-003412로 두었습니다. 예시 DB에는 220-581-003412입니다

## 배우지 않은 것

Dart와 Flutter는 처음이라 자주 나오는 것만 적습니다.

| 쓴 것 | 하는 일 | React로 치면 |
|---|---|---|
| StatelessWidget | 값이 바뀌지 않는 화면 조각 | 상태 없는 컴포넌트 |
| StatefulWidget, setState | 값이 바뀌면 다시 그리는 화면 | useState |
| initState | 화면이 열릴 때 한 번 | useEffect( , [ ] ) |
| dispose | 화면이 사라질 때 정리 | useEffect가 돌려주는 함수 |
| build | 화면에 그릴 것을 돌려준다 | return 안의 마크업 |
| Column, Row, Expanded | 세로로, 가로로, 남는 자리 모두 | flex |
| Navigator, MaterialPageRoute | 다음 화면 열기 (lib/common/go.dart에 모음) | useNavigate |
| PopScope | 휴대폰의 뒤로 가기를 막거나 바꾸기 | 없음 |
| TextEditingController | 입력칸의 글자를 들고 있는 것 | 입력칸의 value |
| Future, async, await | 기다렸다가 받는 값 | Promise |
| Timer | 1초마다 하는 일 | setInterval |
| CustomPaint | 선을 직접 그리기 (아이콘, 물결) | svg, canvas |
| String?, ! | 비어 있을 수 있는 값, 비어 있지 않다고 알려 주기 | null 확인 |
| final, const | 한 번 정하면 못 바꾸는 값, 미리 정해 둔 값 | const |
| get | 값처럼 쓰는 함수 | 없음 |
| 목록 안의 if, for | 조건이 맞을 때만, 여러 번 넣기 | 삼항, map |
| Stack, Positioned | 겹쳐 놓기 (카메라 화면 위에 테두리) | position: absolute |
| CameraController | 카메라를 켜고 사진 찍기 (camera 패키지, lib/common/camera.dart) | 없음 |
| File | 휴대폰 안의 파일 (찍은 사진 지우기) | 없음 |
| try, on, catch | 오류가 나면 받아서 처리하기 | try, catch |
| kIsWeb | 크롬(웹)에서 돌고 있으면 true (client.dart의 서버 주소, camera.dart의 사진 지우기) | 없음 (React는 늘 웹) |
| web_dev_config.yaml의 proxy | 크롬에서 `/api` 요청을 서버1로 넘긴다 | vite.config.js의 proxy |
