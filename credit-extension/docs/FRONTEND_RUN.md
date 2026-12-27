# PHASE 08 로컬 화면 구현 체크포인트

## PHASE 09-5 독립 UI 개선 — 최신 실행 범위

고객 상태별 화면·Fink 로고/하단 메뉴·금융 카드, 직원 흰 사이드바/선택형 심사·관리 화면을 보완했다. 고객 UUID/내부 상태 입력을 없앴고 서버 조회 내역에서 자동 선택한다. 인증은 아직 **독립 local-demo**의 메모리 Basic/CSRF이며 기존 앱 JWT/직원 쿠키 통합 완료가 아니다. 금융 미확정키만 검증된 회원 범위별 저장하고 비밀번호/인증 토큰은 저장하지 않는다. 만기·미납·이력 부족/null 점수와 금액을 정상/0으로 가장하지 않는다.

지정 Flutter SDK로 analyze 문제0·테스트6·Web release build, React build에 성공했다. 새 디자인 검증은 별도 정적 포트14001/15174와 명시적 브라우저 fixture만 사용했다. 원래 PHASE08의 실제 local-demo API 20검사와 이번 화면 fixture 검사를 혼동하지 않는다. 아래 기존 전체 실행은 독립 데이터에서만 사용하며 V018~V021 개발 migration은 별도 승인 전 실행하지 않는다.

금융 연결 없이 현재 빌드 디자인만 Chrome에서 재검증:

```cmd
cd /d C:\Users\pjoo6\regular-project-2\credit-extension\frontend\staff-web
node ui-review.mjs
```

스크린샷/결과는 `credit-extension\.local\ui-review\`에 저장한다. static preview 자체는 API에503을 반환하며 금융 프록시가 아니다. 테스트가 만든 서버/브라우저만 종료한다. 자세한 구현/남은 기존 앱 연결 파일별 승인안은 [PHASE094CD_UI.md](PHASE094CD_UI.md)를 따른다. 아래 미완료 목록은 PHASE08 당시 기록이다.

## 재개 후 최종 상태 (아래 이전 체크포인트보다 우선)

Flutter 3.50.4/Dart3.14.4, 지정 SDK로 pub get/analyze(문제0)/Web build 성공. 기존 앱과 같은 material_ui를 사용한다. React build 성공. Chrome에서 고객 Flutter 렌더링을 확인하고 직원 로그인·승인을 화면 조작으로 검증했다. 동일 출처 브라우저 API로 신청→승인 조건→동의→OTP→활성화→인출1000원→일반 상환1000원→원금0/가용한도50만원→이자 조회→분석 저장/조회까지 20개 검사를 통과했다. 고객/직원 교차 접근403도 포함한다. 전체 고객 Flutter 화면의 클릭 흐름을 자동 검증한 것은 아니다.

고객 홈 원금/한도/소진율 카드, 실제 관측 원금 차트, 필드별 금융 내역, 선택형 계약/신청/연장 내역, 연장 조건 동의/OTP/활성화, 종료 결과 및 동일 키 이전 요청 확인을 보완했다. 원금 차트는 실제 보고서 일별 관측 순서이며 가짜 데이터를 채우지 않는다. 직원 금리 예약·지연 청구 검토·실패 작업 재대기/스케줄러 요청 입력을 추가했다. 직원 전용 금리 전체 이력/청구 목록 API가 없는 범위는 전체 조회를 제공한다고 주장하지 않는다.

기존 경로에서 IBM Plex Sans KR ttf/otf 자산을 찾지 못했다. 없는 파일을 참조하지 않으며 브라우저 대체 폰트를 사용한다. 기존 색·흰색 레이아웃·하단 메뉴·직원 사이드바/각진 테이블을 계승하지만 기존 서비스의 모든 디자인·화면 이동을 완전히 복제한 것은 아니다.

### 통합 실행 (저장소 루트, Windows CMD)

사전 조건: 기존 전용 DB/모델/계정 준비, 고객 flutter build web, 직원 npm ci 완료. SDK는 C:\Users\pjoo6\develop\flutter\bin\flutter.bat을 사용할 수 있다.

```cmd
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\analysis_demo.py run --ui
```

기존 supervisor가 PostgreSQL15432를 확인하고 API18080/AI18000/고객14000/직원15173을 시작한다. 이미 점유된 포트는 거부한다. Ctrl+C는 시작한 자체 4개 서버만 종료하며 PostgreSQL과 데이터는 보존한다. 전용 PG도 종료하려면 기존 pg_runtime.py stop을 별도로 사용한다. Redis는 direct-local로 미구성 상태를 유지한다. 브라우저 검증은 새 독립 테스트 세션에서만 다음 명령으로 수행한다. 기존 세션/검증 자료는 삭제하지 않고 보존한다.

```cmd
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\demo.py setup --new-session
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\analysis_demo.py run --ui --check --browser-check
```

setup --new-session은 현재 로컬 테스트 계정을 새 UUID로 전환한다. 이미 실행 중인 서버를 종료한 뒤 사용한다. 브라우저 검증은 기존 Chrome 경로와 playwright-core를 사용하며 새 브라우저를 설치하지 않는다. 결과와 로그인 화면 캡처는 .local/phase08-browser.json 및 phase08-*-login.png에만 저장한다. 인증값은 DPAPI helper에서 메모리로 전달하며 출력/스크린샷에 남기지 않는다.

고객/직원 비밀번호는 기존 demo.py credential customer 또는 credential staff로 클립보드에 전달받는다. OTP는 실제 SMS가 아니라 기존 demo.py otp CHALLENGE_UUID로 전달받으며 사용 후 clear-clipboard를 수행한다. 운영 인증/FDS/SMS/Redis 연동과 Python3.12 검증은 여전히 미완료다. 페이지를 새로 고치면 메모리 요청 키가 사라지므로 미확정 금융 요청은 재입력 전 거래 이력을 반드시 확인한다.

PHASE 09에서 남은 실제 고객 화면 전체 클릭·모바일 크기·연장/종료 장기 시나리오·교차 탭/새로고침 복구 UX를 직접 확인할 수 있는 상태다. UI 전용 변경이므로 기존 백엔드 전체 회귀 테스트는 반복하지 않았다. 아래 내용은 재개 이전의 기록이다.

## UI 근거

- front/member-app/lib/main.dart, common/colors.dart, common/frame.dart, common/go.dart: IBM Plex Sans KR, #D6006F, 흰색 바탕, 제한된 화면 폭, Material 화면 이동 및 하단 메뉴.
- front/staff-web/src/components/staff/StaffLayout.jsx, css/common.css, css/staff.css: 흰색 헤더/사이드바, #0C6B5E, 각진 입력·테이블·상태색, #F0F2F4 바탕.
- 기존 React 19.2.8/Vite 8.3.0을 독립 설치했다. 실제 Node22.15.1/npm10.9.2. 기존 node_modules를 런타임 의존성으로 사용하지 않는다.
- 폰트 파일은 아직 독립 프로젝트에 포함하지 않아 설치되지 않은 환경에서는 sans-serif로 대체된다. 기존 카드·아이콘·폰트·화면 이동을 완전히 계승했다고 주장하지 않는다.

## 실제 구현 범위

고객 Flutter 소스: 메모리 Basic 로그인/고객 역할 확인, 내 신청/계약 조회, 희망 한도·납부일 신청, 승인 조건/약관 조회·동의·OTP·활성화, 인출 확인, 일반 상환 미리보기/확인, 이자·납부·금리·거래/연장 내역 조회, 연장 신청, 종료 요청, 분석 요청/리포트/이력. 현재 상세 결과는 원본 필드 표시 초안이며 최종 상품 카드/차트 화면이 아니다. 요청 키는 같은 경로/내용에 재사용하고 새 거래는 별도 확인을 받는다. 자동 재시도는 없다.

직원 React: 메모리 Basic 로그인/승인 역할 확인, 신청 목록/상세/추천/심사 이력, 한도·금리·사유 승인/거절, 계약 목록/금융 상세, 연장 목록/승인/거절, 스케줄러 상태/알림 기록, 위험 구간·모델 평가·고객 분석 이력·분석 요청. 원본 API 결과 기반 테이블이며 가짜 집계는 없다.

Basic/CSRF와 서버 소유권은 유지한다. 비밀번호는 로컬 실행 도구로 클립보드에 전달받고 브라우저 메모리에서만 사용한다. localStorage/sessionStorage/URL/번들에 인증값을 넣지 않는다. OTP는 기존 demo.py otp 절차로만 확인하며 화면 응답에서 생성하지 않는다. 일반 운영 JWT/FDS/SMS 연결은 없다.

## Windows CMD 실행

기존 PostgreSQL/모델/테스트 계정 준비 절차는 ML_DESIGN.md와 TALEND_LOCAL_DEMO.md를 따른다. 아래 서버는 루프백 전용이다.

```cmd
cd /d C:\Users\pjoo6\regular-project-2
credit-extension\database\.venv\Scripts\python.exe -B credit-extension\database\analysis_demo.py run
```

별도 CMD의 직원 웹:

```cmd
cd /d C:\Users\pjoo6\regular-project-2\credit-extension\frontend\staff-web
npm.cmd ci --cache ../../.cache/npm --ignore-scripts --no-audit --no-fund
npm.cmd run dev
```

http://127.0.0.1:15173 사용. vite preview는 API 프록시를 제공하지 않으므로 로그인 시연에 사용하지 않는다. 각 CMD의 Ctrl+C로 해당 실행만 종료한다.

Flutter는 사용자가 준비한 실행기가 있는 환경에서 다음 명령을 검증해야 한다. 이번 PC에서 실행된 것으로 기록하지 않는다.

```cmd
cd /d C:\Users\pjoo6\regular-project-2\credit-extension\frontend\member-app
flutter pub get
flutter analyze
flutter build web
node serve.mjs
```

http://127.0.0.1:14000 사용. Flutter dev server 자체로 실행하면 상대 API 프록시가 없으므로 위 빌드/전용 프록시를 사용한다. 고객 프록시는 18080의 /api/credit만 전달하며 인증값 주입/CORS 허용을 하지 않는다. 직원도 Vite의 동일 출처 프록시를 사용한다. 전용 데이터/서버는 기존 팀 환경과 공유하지 않는다.

## 미완료 및 다음 작업

1. Flutter 실행기 확보 후 analyze/build 및 실제 응답 필드 검증. 시스템 설치는 이번 작업에서 하지 않았다.
2. 고객 계약 카드·금액 형식·차트·상태별 화면·연장 조건 동의/OTP/활성화·미확정 거래 결과 조회 UX 보완. 수동 ID 입력을 선택형 내역 탐색으로 대체.
3. 직원 금리 관리·지연 청구 검토·작업 복구 입력 화면 및 고객별 기간 추이 보완.
4. 공통 인증/통신 모듈 분리·접근성·모바일 레이아웃·폰트 자산 보완. 단순 빌드 통과와 UI 완성은 구분.
5. 실제 브라우저 고객→직원 심사→약정→인출/상환→분석 및 오류·권한 검증. 전체 통합 실행 도구는 아직 없으며 기존 백엔드 supervisor와 별도 UI 명령만 있다.

백엔드/마이그레이션을 변경하지 않았으며 기존 전체 회귀 테스트는 반복하지 않았다. 실제 Redis 및 Python3.12 미검증 상태는 그대로다.
