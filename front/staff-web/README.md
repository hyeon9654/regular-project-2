# Fink! 직원 웹

직원 업무 12화면(S1-S12)과 시황 8화면(T1-T8)을 React로 만든 것입니다.
원본 화면은 `C:\BANK\design\final\screens`의 HTML입니다.

## 켜는 법

```powershell
npm run dev
```

`http://localhost:5173`을 엽니다. 다른 PC에서는 먼저 `npm install`을 한 번 합니다.
Node.js 22.13 이상이 필요합니다.

## 예시 로그인

지금은 서버에 요청하지 않고 `src/data`의 예시 값을 보여 줍니다.

| 사번 | 직원 | 볼 수 있는 화면 |
|---|---|---|
| 20190412 | 사원 김하늘 | S3-S7, S10, S11, 시황 |
| 20120301 | 팀장 박지훈 | S4-S6, S8, S9, S11, S12, 시황 |

비밀번호는 아무 글자, 인증번호는 아무 숫자 6자리입니다.

## 화면과 파일

직원 업무 (`src/pages/staff`)

| 화면 | 주소 | 파일 |
|---|---|---|
| S1 직원 로그인 | /login | Login.jsx |
| S2 본인인증 | /login/otp | LoginOtp.jsx |
| S3 내 업무 대시보드 (사원) | / | Dashboard.jsx |
| S4 이상거래 탐지 알림 로그 | /alerts, /alerts?page=2 | AlertList.jsx |
| S5 이상거래 상세 보고 | /alerts/사건번호 | AlertDetail.jsx |
| S6 소명서류 확인 · 판정 · 상신 | /evidence/사건번호?file=2 | EvidenceReview.jsx |
| S7 보고서 작성 · 결재 상신 (사원) | /reports/보고서번호 | ReportWrite.jsx |
| S8 상신된 서류 알림 로그 (팀장) | /approvals, /approvals?page=2 | SubmitList.jsx |
| S9 최종 결재 (팀장) | /approvals/보고서번호 | Approval.jsx |
| S10 계좌 동결 · 해제 요청 (사원) | /freeze?caseNo=사건번호&type=동결 | FreezeRequest.jsx |
| S11 거래내역 조회 | /ledger?from=2026.11.26&to=2026.11.26&type=입금 | LedgerList.jsx |
| S12 등록 PC · 접속 기록 (팀장) | /pcs | PcAndAccess.jsx |
| 이 PC 등록 (로그인 전, 팀장이 새 PC에서) | /login/pc | PcRegister.jsx |

시황 (`src/pages/market`)

| 화면 | 주소 | 파일 |
|---|---|---|
| T1 오늘, T7 휴대폰 | /market | Today.jsx, TodayMobile.jsx |
| T2 이슈 Top 20 | /market/issues?id=이슈번호&all=1 | IssueTop.jsx |
| T3 예측 작성, T8 휴대폰 | /market/predict, /market/predict?add=이슈번호 | Prediction.jsx, PredictionDesk.jsx, PredictionMobile.jsx |
| T4 AI 도우미 | /market/ai | Assistant.jsx |
| T5 채점 · AI 피드백 | /market/review?date=2026-11-26 | Review.jsx |
| T6 관리 | /market/admin | Admin.jsx |

## 주소에 담는 것

새로고침, 뒤로 가기, 주소 복사로 같은 화면이 다시 열리도록 화면의 상태를 주소에 담습니다.

| 담는 것 | 자리 | 예 |
|---|---|---|
| 화면 하나가 가리키는 대상 (사건, 보고서) | 경로 | /alerts/CA-20261126-0007 |
| 같은 화면 안에서 고른 것, 더 본 쪽, 조회 조건 | ? 뒤 | /ledger?type=입금, /alerts?page=2 |

- 화면 안에서 고르기와 더 보기는 뒤로 가기 기록을 늘리지 않습니다. 조회는 조회할 때마다 기록이 남아 뒤로 가기로 앞 조건에 돌아갑니다.
- 계좌번호는 주소에 넣지 않고 브라우저 기록 칸(`location.state`)에 둡니다. 주소는 방문 기록과 서버 접속 기록에 남기 때문입니다. 새로고침과 뒤로 가기에는 그대로 남습니다.
- 쓰고 있는 글(판정, 보고서, 예측)은 주소에 넣지 않습니다. 판정과 보고서는 임시 저장으로 서버에 남기고, 예측 임시 저장은 그 브라우저(`localStorage`)에만 둡니다(서버에는 제출한 예측만). AI 도우미 대화는 저장하지 않아 새로고침하면 지워집니다.
- 로그인하지 않고 주소를 열면 로그인 뒤 ? 뒤 조건까지 그대로 돌아갑니다.
- 배포할 때는 서버가 모르는 주소(/alerts/CA-...)에도 index.html을 돌려줘야 새로고침이 됩니다. `npm run dev`는 저절로 됩니다.

## 폴더

| 폴더 | 하는 일 |
|---|---|
| src/api | 서버1에 부탁하는 일 (client.js, staffApi.js, marketApi.js) |
| src/data | 예시 값 |
| src/pages | 화면 |
| src/components | 화면에서 함께 쓰는 조각 |
| src/css | 모양 (common, staff, market) |

## 서버1에 붙일 때

1. `src/api/staffApi.js`와 `src/api/marketApi.js`의 `[경로 미정]`을 정해진 주소로 바꿉니다.
2. 서버가 보낸 값의 이름이 `src/data`의 예시와 다르면 화면에서 쓰는 이름을 맞춥니다.
3. `src/api/client.js`의 `EXAMPLE`을 `false`로 바꿉니다.

`/api`와 `/csrf`로 시작하는 요청은 `vite.config.js`가 서버1(8080)로 넘깁니다.
쿠키(accessToken)와 CSRF 머리글(X-XSRF-TOKEN) 설정은 `client.js`에 있습니다.

팀이 정해야 하는 것: 로그인과 인증번호, 로그아웃, 화면별 조회, 상신 · 결재 · 동결 요청 · PC 등록, 시황 조회와 저장.

정한 것: T6 관리 조회 4개 (`/api/staff/market/runs`, `/channels`, `/keys`, `/holidays`). 서버는 DB 값을 그대로 보내고, 화면에 보일 이름과 날짜 모양은 `Admin.jsx`가 바꿉니다. 작업 기록에는 받으려던 거래일 `tradeDate`(ECOS, KRX만)와 30분 뒤 다시 확인하는지 `recheck`를 서버가 붙여 보냅니다.
T6 등록 6개는 다시 실행 `POST /runs`, 채널 켜고 끄기 `PUT /channels`, 채널 추가 `POST /channels`, 채널 삭제 `DELETE /channels?channelId=번호`, 휴장일 추가 `POST /holidays`, 휴장일 삭제 `DELETE /holidays?tradeDate=2027-01-01`이고, 서버는 했으면 `true`, 못 했으면 `false`를 돌려줍니다. 휴장일은 오늘부터의 날짜만 지웁니다(지난 휴장일은 지난 회차의 앞 거래일 계산에 씀). 채널은 추가한 순서대로 1부터 번호를 붙여 모두 보여 주고, 많으면 목록 안에서 스크롤합니다.
시황 주소는 모두 시황에 초대한 직원(`market.analyst`)만 쓸 수 있고, T6 등록 6개는 그중 권한이 관리자인 직원만 쓸 수 있습니다. 아니면 서버가 403을 돌려주고, T6은 등록 실패 글을 띄웁니다.
T1·T7 오늘은 시장 값 `GET /api/staff/market/indicators`(ECOS 항목마다 최근 2개, KRX 업종 값이 가장 최근에 온 하루치를 등락률 높은 순서로), 이슈 요약 `GET /issues`(T2와 같음, 앞 3개), 오늘 작업 `GET /runs?date=2026-12-11`(그날 회차 모두), 휴장일 `GET /holidays`를 부릅니다. 앞 거래일보다 바뀐 정도, 업종 1위, 화면 이름은 `Today.jsx`가 계산합니다. 내 예측은 `GET /predictions/now`, 최근 점수는 `GET /predictions`의 앞 2개입니다.
T3·T8 예측은 지금 쓰는 예측 `GET /api/staff/market/predictions/now`(대상일, 잠기는 시각, 제출했으면 그 값)와 제출 `POST /predictions`를 씁니다. 대상일 9시 전까지 다시 제출하면 고쳐지고, 서버는 했으면 `true`, 대상일이 아니거나 값이 틀리면 `false`, 초대하지 않은 직원이면 403입니다.
T5 채점 · AI 피드백은 내 최근 예측 5개 `GET /predictions`에서 채점한 2개를 고릅니다. 채점표 4줄의 글자와 실제 방향은 `Review.jsx`가 만듭니다.
T4 AI 도우미는 `POST /api/staff/market/assistant`에 지금까지 대화(최근 20줄, 맨 끝이 이번 질문)를 보내고 답과 쓴 도구 이름을 받습니다. 10~60초 걸릴 수 있습니다.

## 원본에 화면이 없어 글자만 둔 곳

- 팀장 메뉴의 보고서 조회, 동결 승인
- 업무 화면과 시황 화면을 오가는 단추 (주소 `/market`으로 엽니다)

원본과 다른 곳

- T6 경고 줄은 원본처럼 "ECOS 12.01 12:00 · 11.30 값이 아직 올라오지 않아 30분 뒤 다시 확인"으로 씁니다. 서버1은 ECOS·KRX의 오늘 자료 없음을 17시 30분까지 30분마다 다시 받고, 그 뒤에는 원본에 없는 "값이 아직 올라오지 않음"으로 끝납니다. 자료 없음이 없으면 경고 줄이 나오지 않습니다.
- T6 경고 줄과 다시 실행 버튼은 그 작업의 가장 최근 회차가 자료 없음일 때만 나옵니다. 다시 실행해서 새 회차가 생기면 앞의 자료 없음 줄에서는 사라집니다.
- T6 키 교체 버튼은 서버에 기능이 없어서 안내 글만 띄웁니다. 키는 서버1 설정 파일에서 바꿉니다.
- 로그아웃: PC 화면은 원본처럼 머리글 오른쪽 위에 있습니다. T7(휴대폰 오늘)은 머리글에 자리가 없어서 아래 메뉴의 더보기 안에 더했습니다.
- 창이 1200px보다 좁으면 본문은 옆으로 밀어서 보고, 머리글은 창 폭에 맞춰 왼쪽에 붙어 있어 로그아웃이 늘 보입니다.
- T1 오늘 작업은 서버1·서버3이 실제로 돌리는 5줄(텔레그램 06:00~18:00 10분마다, 이슈 묶기 06:05~18:05 10분마다, ECOS·KRX 08:00, AI 피드백 08:40)입니다. 10분마다 도는 두 줄은 그날 가장 최근 회차의 결과와 시각을 보여 줍니다. AI 피드백 줄은 늦게 채점된 예측을 그날 안에 다시 부탁한 회차도 보여 줍니다. 회차가 없으면 예정 시각 전에는 "대기", 지나면 "없음", 토·일·휴장일에는 "휴장"입니다.
- T2 이슈 Top 20은 그날 회차를 늦은 것부터 고르는 목록으로 보여 줍니다. 회차를 고르지 않으면 가장 최근에 성공한 회차를 보고 1분마다 새 회차가 나왔는지 확인하며, 새 회차로 바뀌어도 보던 이슈를 따라갑니다. 이슈마다 앞 회차와 견줘 "새 이슈", "2 오름", "1 내림", "-"를 붙입니다(T1 이슈 요약도 같음).
- T6 작업 기록의 최근 10줄에는 10분마다 도는 텔레그램, 이슈 묶기를 최근 2줄씩만 넣습니다. 텔레그램 자료 없음(10분 사이 새 글 없음)은 흔해서 경고 줄에 세지 않습니다.
- T1 국고채 3년은 ECOS가 주는 소수 셋째 자리까지 보입니다(원본 예시는 둘째 자리). 업종 1위는 같은 날 코스피 값이 아직 없으면 "코스피 비교 전"으로 씁니다.
- T1·T7 잠금 글은 대상일이 오늘이면 "09:00 잠금 · 47분 남음", 다른 날이면 "12.14 (월) 09:00 잠금"입니다. 아직 제출하지 않았으면 "아직 제출한 예측이 없습니다"와 "예측 쓰기" 버튼을 보여 줍니다.
- T3 머리글의 시각은 임시 저장한 시각, 없으면 처음 제출한 시각입니다(다시 제출해도 바뀌지 않음, prediction 표에 created_at만 있음). 잠금까지 1시간이 넘으면 "3시간 12분", 하루가 넘으면 "2일"로 씁니다.
