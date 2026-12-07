# Fink! 프론트 (회원 앱 · 직원 웹)

팀원이 크롬에서 화면을 보면서 백엔드를 만들 수 있게 정리한 안내입니다.
지금은 둘 다 예시 상태입니다. 서버에 요청하지 않고 앱 안의 예시 값을 보여 줍니다.

| 폴더 | 화면 | 만든 도구 | 크롬 주소 |
|---|---|---|---|
| member-app | 회원 앱 50화면 (휴대폰 앱) | Flutter | http://localhost:4000 |
| staff-web | 직원 업무 12화면, 시황 8화면 | React | http://localhost:5173 |

화면별 파일과 자세한 설명은 각 폴더의 README에 있습니다.

## 1. 받기

front 폴더가 main에 합쳐지기 전에는 Judy 브랜치에 있습니다.
내 브랜치 작업과 섞이지 않게 다른 폴더에 따로 받습니다.

```powershell
git clone -b Judy https://github.com/hyeon9654/regular-project-2.git fink-front
```

main에 합쳐진 뒤에는 각자 저장소의 front 폴더를 씁니다.

## 2. 처음 한 번 설치

| 프로그램 | 버전 | 쓰는 곳 |
|---|---|---|
| Git | 최신 | 저장소 받기 (Flutter도 씀) |
| Chrome | 최신 | 둘 다 |
| Node.js | 22.13 이상 | 직원 웹 |
| Flutter | 3.47 이상 (만든 PC는 3.50.1) | 회원 앱 |

### Flutter 설치 (윈도우)

크롬에서만 볼 거라면 안드로이드 스튜디오는 없어도 됩니다.
공식 안내는 https://docs.flutter.dev/install/manual 입니다.

1. 공식 안내의 Download the Flutter SDK bundle에서 `flutter_windows_3.50.1-stable.zip`을 받습니다.
2. 압축을 `C:\Users\내이름\develop`에 풉니다. 경로에 한글과 띄어쓰기가 없어야 해서, 사용자 폴더 이름이 한글이면 `C:\develop`에 풉니다.
3. 윈도우 검색에서 `계정의 환경 변수 편집`을 열고, 사용자 변수의 Path에 압축을 푼 폴더 안의 `flutter\bin`을 더합니다.
4. PowerShell을 새로 열고 확인합니다.

```powershell
flutter doctor
```

`Chrome - develop for the web` 줄에 [✓]가 있으면 됩니다. Android toolchain이나 Visual Studio 줄의 [!], [✗]는 크롬으로만 볼 때는 그대로 둡니다.

## 3. 직원 웹 (React) 보기

staff-web 폴더에서 차례로 실행합니다. `npm install`은 처음 한 번만 합니다.

```powershell
npm install
```

```powershell
npm run dev
```

- `http://localhost:5173`을 엽니다. 시황 화면은 `http://localhost:5173/market`입니다.
- 예시 로그인: 사번 20190412(사원) 또는 20120301(팀장), 비밀번호는 아무 글자, 인증번호는 아무 숫자 6자리입니다.
- 끌 때는 터미널에서 Ctrl+C를 누릅니다.

## 4. 회원 앱 (Flutter) 크롬에서 보기

에뮬레이터나 휴대폰 없이 크롬에서 봅니다. member-app 폴더에서 차례로 실행합니다.

```powershell
flutter pub get
```

```powershell
flutter run -d chrome
```

- 새 크롬 창에 `http://localhost:4000`으로 열립니다. 처음에는 30초쯤 걸립니다.
- 휴대폰 크기로 보기: 크롬에서 F12를 누르고 Ctrl+Shift+M을 누른 뒤, 위쪽 크기 칸에 412와 915를 넣습니다. 그냥 보면 화면이 옆으로 늘어납니다.
- 첫 화면으로 돌아가기: 새로고침(F5). 예시 값도 처음으로 돌아갑니다.
- 브라우저의 뒤로 가기는 휴대폰의 뒤로 가기처럼 앞 화면으로 갑니다.
- 코드를 고친 뒤 터미널에서 r을 누르면 바로 바뀝니다. 바뀌지 않으면 R(처음부터 다시)을 누릅니다. 끌 때는 q를 누릅니다.
- 쓰던 크롬으로 열고 싶으면 `flutter run -d web-server`를 하고 `http://localhost:4000`을 엽니다.

예시로 보는 법

| 보고 싶은 것 | 하는 일 |
|---|---|
| 홈 | 첫 화면에서 아무 숫자 6자리 |
| 회원가입 | 첫 화면의 아이디로 로그인, 회원가입 차례로 누르기 |
| 계좌 개설 (8단계) | 홈 인사말 오른쪽의 계좌 개설. 정보 확인에는 아무 이름이나 적습니다 |
| 신분증, 얼굴 촬영 | 카메라가 있으면 크롬이 권한을 묻습니다. 카메라가 없거나 막아도 예시 상태라 촬영을 누르면 넘어갑니다 |
| 계좌 비밀번호가 틀릴 때 | 입금하기, 출금하기, 이체하기 다음에 0000. 다른 네 자리는 맞다고 봅니다 |
| 잔액 부족 | 출금이나 이체에서 잔액보다 큰 금액 |
| 이체 거절과 동결 | 받는 계좌에 110-427-306918 |

더 많은 경우는 member-app/README.md의 "예시로 보는 법"에 있습니다.

## 5. 백엔드를 만들 때 볼 곳

| 알고 싶은 것 | 회원 앱 | 직원 웹 |
|---|---|---|
| 서버1에 부탁하는 일 (API를 부르는 곳) | member-app/lib/api | staff-web/src/api |
| 아직 정하지 않은 주소 | 코드에서 `[경로 미정]` 찾기 | 같음 |
| 화면이 기다리는 값의 모양 | member-app/lib/data/models.dart, sample.dart | staff-web/src/data |
| 화면과 파일 | member-app/README.md | staff-web/README.md |
| 팀이 정해야 하는 것 | member-app/README.md의 "서버1에 붙일 때" | staff-web/README.md의 "서버1에 붙일 때" |

## 6. 서버1에 붙여 보기

서버1(external-server)을 8080으로 켜 둔 뒤 바꿉니다.

| 할 일 | 회원 앱 | 직원 웹 |
|---|---|---|
| 정한 주소 넣기 | lib/api의 `[경로 미정]` | src/api의 `[경로 미정]` |
| 예시 끄기 | lib/api/client.dart의 `isExample = false` | src/api/client.js의 `EXAMPLE = false` |
| 8080으로 넘기는 설정 | web_dev_config.yaml (`/api`) | vite.config.js (`/api`, `/csrf`) |

- 크롬에서는 앱 주소(4000, 5173)로 보낸 요청을 개발 서버가 8080으로 넘깁니다. 브라우저에는 같은 주소로 보여서 서버1에 CORS 설정이 없어도 됩니다.
- 회원 앱은 크롬에서 사진(신분증, 얼굴)을 서버로 보낼 수 없습니다. 휴대폰 안의 파일 위치로 보내는 방식이라 사진 API는 휴대폰으로 확인합니다.
- 회원 앱을 휴대폰이나 에뮬레이터로 켜는 법은 member-app/README.md에 있습니다.

## 7. 문제가 생길 때

| 모습 | 할 일 |
|---|---|
| `flutter`를 찾을 수 없음 | Path에 `flutter\bin`을 넣었는지 보고 PowerShell을 새로 엽니다 |
| 4000이나 5173을 이미 쓰고 있다는 오류 | 그 포트를 쓰는 프로그램을 끄거나, member-app/web_dev_config.yaml의 port, staff-web/vite.config.js의 port를 바꿉니다 |
| 회원 앱이 흰 화면에서 멈춤 | 인터넷 연결을 확인합니다. 크롬판은 화면을 그리는 부품을 처음에 gstatic.com에서 받습니다 |
| 회원 앱의 한글 몇 글자가 잠깐 네모로 보임 | 한글 글꼴을 불러오는 동안입니다. 곧 바뀝니다 |
| 회원 앱 화면이 옆으로 늘어나 보임 | F12, Ctrl+Shift+M으로 크기를 412 × 915로 맞춥니다 |
| `npm install` 오류 | `node -v`로 22.13 이상인지 봅니다 |
