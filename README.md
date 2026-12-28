<a id="readme-top"></a>

<div align="center">

<img src="https://capsule-render.vercel.app/api?type=waving&color=0:A8005A,100:1E3A5F&height=220&section=header&text=Fink!&fontSize=80&fontColor=ffffff&fontAlignY=38&desc=AI%EC%99%80%20%EC%97%85%EB%AC%B4%20%EC%9E%90%EB%8F%99%ED%99%94%EB%A1%9C%20%EC%9E%87%EB%8A%94%20%EC%9D%80%ED%96%89%20%ED%86%B5%ED%95%A9%20%EC%97%85%EB%AC%B4%20%ED%94%8C%EB%9E%AB%ED%8F%BC&descAlignY=60&descSize=20&animation=fadeIn" width="100%" alt="Fink!" />

**이상거래 탐지부터 계좌 동결, 소명 대조, 결재까지 AI와 업무 자동화로 잇고,<br />직원이 장 전에 낸 시황 예측을 실제 시장 결과로 자동 채점하는 트레이닝까지 담은 은행 통합 업무 플랫폼**

![상태](https://img.shields.io/badge/상태-개발_중-F59E0B?style=flat-square)
![기간](https://img.shields.io/badge/기간-2026.11_~_진행_중-0F172A?style=flat-square)
![팀](https://img.shields.io/badge/팀-5명-2563EB?style=flat-square)
![Last commit](https://img.shields.io/github/last-commit/hyeon9654/regular-project-2?style=flat-square&label=마지막%20커밋)
![Commit activity](https://img.shields.io/github/commit-activity/w/hyeon9654/regular-project-2?style=flat-square&label=주간%20커밋)

<img src="https://skillicons.dev/icons?i=java,spring,postgres,redis,python,fastapi,flutter,react,aws,figma&perline=10" alt="기술 아이콘" />

</div>

<br />

> [!IMPORTANT]
> Fink!는 금융회사의 내부망과 외부망 분리, 접근 통제를 AWS 위에서 **흉내 내 보는 교육용 프로젝트**입니다. 실제 물리적 망 분리가 아니라 VPC와 서브넷, 보안 그룹으로 나눈 논리적 분리입니다.

<details open>
<summary><b>📌 목차</b></summary>
<br />

1. [한눈에 보기](#-한눈에-보기)
2. [화면](#-화면)
3. [서비스 구성](#-서비스-구성)
4. [아키텍처](#-아키텍처)
5. [아키텍처 결정 기록](#-아키텍처-결정-기록)
6. [이체는 이렇게 원장에 남습니다](#-이체는-이렇게-원장에-남습니다)
7. [이상거래 대응 흐름](#-이상거래-대응-흐름)
8. [시황 분석과 예측 트레이닝](#-시황-분석과-예측-트레이닝)
9. [트러블슈팅](#-트러블슈팅)
10. [데이터베이스](#-데이터베이스)
11. [기술 스택](#-기술-스택)
12. [진행 상황](#-진행-상황)
13. [실행 방법](#%EF%B8%8F-실행-방법)
14. [폴더 구조](#-폴더-구조)
15. [협업 규칙](#-협업-규칙)
16. [팀](#-팀)

</details>

<br />

## 👀 한눈에 보기

<table>
<tr>
<td align="center" width="25%"><h3>서버 3대</h3>관문, 원장, 분석(시황 포함)으로<br />역할과 망을 나눔</td>
<td align="center" width="25%"><h3>인터넷 1곳</h3>바깥과 이어지는 서버는<br />서버1 하나</td>
<td align="center" width="25%"><h3>DB 3개, 표 44개</h3>서비스 25, 원장 5, 시황 14</td>
<td align="center" width="25%"><h3>화면 70개</h3>회원 앱 50, 직원 웹 12,<br />시황 터미널 8</td>
</tr>
</table>

| 사용자 | 하는 일 |
|---|---|
| 👤 회원 (Flutter 앱) | 가입과 본인인증, 신분증 확인으로 계좌 개설, 입출금과 이체, 동결 알림을 받으면 소명 서류 제출 |
| 🧑‍💼 직원 (등록된 PC의 웹) | 이상거래 사건 확인, 소명 서류와 거래 대조, 보고서 작성과 결재 상신, 계좌 동결과 해제 요청 |
| 👔 팀장 | 보고서 결재 (마우스 서명), 동결과 해제 최종 승인 |
| 📈 초대받은 직원 (시황 터미널) | 오늘의 이슈 Top 20 확인, 장 시작 전 시황 예측 제출, 자동 채점과 AI 피드백, AI 도우미에게 묻기 |

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 📸 화면

> [!NOTE]
> 직원 웹은 `front/staff-web`의 React 코드를 예시 데이터로 띄워 찍은 화면입니다(서버 API 연결 전). 회원 앱은 Flutter 앱의 바탕이 된 화면 시안(HTML)입니다.

### 👤 회원 앱

<table>
<tr>
<td width="25%" valign="top" align="center">
<img src="front/screenshots/app-home.png" width="100%" alt="홈 화면" />
<br /><b>홈</b><br />
<sub>잔액과 최근 거래, 입금, 출금, 이체</sub>
</td>
<td width="25%" valign="top" align="center">
<img src="front/screenshots/app-transfer.png" width="100%" alt="이체 최종 확인 화면" />
<br /><b>이체 최종 확인</b><br />
<sub>받는 분과 금액, 이체 후 잔액을 한 번 더 확인</sub>
</td>
<td width="25%" valign="top" align="center">
<img src="front/screenshots/app-frozen.png" width="100%" alt="이용 제한 안내 화면" />
<br /><b>이용 제한 안내</b><br />
<sub>이상거래로 동결되면 홈에서 바로 안내</sub>
</td>
<td width="25%" valign="top" align="center">
<img src="front/screenshots/app-evidence.png" width="100%" alt="소명서류 제출 화면" />
<br /><b>소명서류 제출</b><br />
<sub>기한 안에 거래 경위와 증빙 서류 제출</sub>
</td>
</tr>
</table>

### 🧑‍💼 직원 웹

<table>
<tr>
<td width="50%" valign="top" align="center">
<img src="front/screenshots/web-dashboard.png" width="100%" alt="내 업무 화면" />
<br /><b>내 업무</b><br />
<sub>처리할 사건과 자동화 작업 상태</sub>
</td>
<td width="50%" valign="top" align="center">
<img src="front/screenshots/web-alert-detail.png" width="100%" alt="이상거래 상세 보고 화면" />
<br /><b>이상거래 상세 보고</b><br />
<sub>탐지 근거, 관련 거래, 처리 단계</sub>
</td>
</tr>
<tr>
<td width="50%" valign="top" align="center">
<img src="front/screenshots/web-freeze.png" width="100%" alt="계좌 동결, 해제 요청 화면" />
<br /><b>계좌 동결, 해제 요청</b><br />
<sub>사원이 요청하고 팀장이 승인하면 원장(DB2)에 동결 기록 추가</sub>
</td>
<td width="50%" valign="top" align="center">
<img src="front/screenshots/web-approval.png" width="100%" alt="팀장 최종 결재 화면" />
<br /><b>팀장 최종 결재</b><br />
<sub>보고서와 첨부를 확인하고 서명으로 결재</sub>
</td>
</tr>
</table>

<details>
<summary><b>직원 웹 화면 더 보기</b></summary>
<br />

<table>
<tr>
<td width="50%" valign="top" align="center">
<img src="front/screenshots/web-ledger.png" width="100%" alt="거래내역 조회 화면" />
<br /><b>거래내역 조회</b><br />
<sub>원장의 DB1 사본을 기간과 계좌로 조회</sub>
</td>
<td width="50%" valign="top" align="center">
<img src="front/screenshots/web-evidence.png" width="100%" alt="소명서류 확인 화면" />
<br /><b>소명서류 확인</b><br />
<sub>회원이 낸 서류와 거래를 항목별로 대조</sub>
</td>
</tr>
</table>

</details>

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🧩 서비스 구성

```mermaid
mindmap
  root((Fink!))
    회원 앱
      가입과 본인인증
      신분증 OCR로 계좌 개설
      입출금과 이체
      동결 알림과 소명 제출
    직원 웹
      이상거래 사건
      소명 대조
      보고서와 결재
      동결과 해제
      원장 조회와 PC 관리
    시황 터미널
      오늘의 이슈 Top 20
      장 전 예측 09시 잠금
      자동 채점과 복기
      AI 피드백과 AI 도우미
    보안
      망 분리와 VPC 피어링
      mTLS
      감사 로그
      원장은 추가만
```

| 디렉터리 | 서버 | 하는 일 | 포트 |
|---|---|---|---|
| `external-server` | **서버1, 관문** (Spring Boot) | 회원과 직원 API, 인터넷과 이어지는 유일한 서버. 바깥 API 키도 여기만 가짐 | 8080 |
| `internal-server` | **서버2, 원장** (Spring Boot) | 입출금과 이체 처리, 동결과 해제 등록. 서버1의 요청만 mTLS로 받음 | 8081 |
| `ai-server` | **서버3, 분석** (FastAPI) | 신분증 OCR, 셀카 비교, 이상거래 위험 점수, 09시 일일 리포트. `market/`은 시황 이슈 묶기, AI 피드백, AI 도우미 | 8000 |
| `infra` | AWS | VPC, 서브넷, 라우팅, 피어링 문서 | |

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🧱 아키텍처

> [!NOTE]
> **원칙 세 가지**
> 1. 인터넷과 이어지는 서버는 **서버1 하나**입니다. 바깥 통신과 API 키도 서버1에만 둡니다.
> 2. 원장(서버2, DB2)은 **인터넷 게이트웨이가 없는 별도 VPC**에 두고, 서버1의 요청만 VPC 피어링과 mTLS로 받습니다.
> 3. 분석 서버(서버3, 시황 포함)는 **DB 계정도 인터넷 길도 없이** 서버1과 Redis 큐로만 주고받습니다.

```mermaid
flowchart LR
    subgraph USERS[사용자]
        APP[회원 앱<br/>Flutter]
        WEB[직원 웹<br/>React]
        TERM[시황 터미널<br/>초대받은 직원]
    end

    subgraph SVC[서비스 VPC]
        subgraph PUB[공개 서브넷]
            S1[서버1 관문<br/>Nginx 443<br/>Spring Boot]
        end
        subgraph PRI[사설 서브넷, 인터넷 길 없음]
            S3[서버3 분석<br/>FastAPI<br/>OCR, 이상거래 탐지,<br/>시황 이슈 묶기와 AI]
            DB1[(DB1 서비스 25개<br/>시황 DB 14개)]
        end
    end

    subgraph LED[원장 VPC, 인터넷 게이트웨이 없음]
        S2[서버2 원장<br/>Spring Boot]
        DB2[(DB2 원장 5개<br/>조회와 추가만)]
    end

    EXT[바깥 API<br/>문자, 텔레그램,<br/>ECOS, KRX, LLM]

    APP -->|HTTPS| S1
    WEB -->|HTTPS| S1
    TERM -->|HTTPS| S1
    S1 <-->|바깥 통신과 키는 여기만| EXT
    S1 --> DB1
    S1 -->|OCR, 탐지 요청| S3
    S1 -->|시황 묶기, 피드백, 도우미 요청| S3
    S3 -->|시황 AI 요청, 결과 등록| S1
    S1 ==>|VPC 피어링 + mTLS| S2
    S2 --> DB2
    S2 -. 1분마다 새 거래 사본, 00시 대사 .-> S1
```

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🧭 아키텍처 결정 기록

**서버 한 대에 역할 하나**, 그리고 11월 27일 검토에서 나온 **직원이 원장 DB를 바로 건드리면 안 된다**는 의견에서 출발했습니다. 그 뒤의 결정은 모두 이 두 원칙을 지키는 쪽으로 골랐습니다.

| 고민 | 후보 | 고른 것 | 이유 |
|---|---|---|---|
| 원장을 어떻게 떼어 놓을까 | A안 VPC 하나에 서브넷 나누기, B안 VPC 두 개와 피어링 | **B안** | A안은 VPC 안 기본 경로를 지울 수 없어 서버1과 원장 DB 사이가 보안 그룹 하나뿐입니다. B안은 서버1 서브넷에서 서버2 서브넷으로 가는 길만 열어, 원장 DB 서브넷으로는 길 자체가 없습니다 |
| 서버1과 서버2는 어떻게 주고받을까 | 메시지 큐, 중계 서버, 내부 API | **피어링 위 내부 API + mTLS** | 잔액과 오늘 거래 조회처럼 바로 답이 필요한 요청이 중심입니다. 큐는 알림처럼 보내고 끝나는 일에 맞습니다 |
| 인터넷은 어디서 쓸까 | 서버4도 공개 서브넷, 서버1만 | **서버1만** | 서버4가 DB 계정 없이 서버1 API로만 저장하게 되면서 서버4 혼자 수집하는 장점이 사라졌습니다. 지킬 문이 하나가 되고 NAT 게이트웨이 비용(월 32달러 이상)도 들지 않습니다 |
| 원장 기록 방식 | 고치기, 더하기만 | **더하기만 (INSERT, SELECT)** | 동결과 해제, 회원 정보 변경도 새 줄로 남깁니다. 계좌의 지금 상태는 가장 최근 기록입니다 |
| 신분증 확인 | 바깥 OCR API, 서버 안 모델 | **서버3 안에서** | 신분증을 밖으로 보내면 개인정보 처리를 맡기는 셈이라, 서버3에는 나가는 길을 두지 않습니다 |
| 앞단 | ALB, Nginx | **Nginx + Let's Encrypt** | 학습 프로젝트라 비용을 줄였습니다 |
| DB | MySQL, PostgreSQL | **PostgreSQL 17** | 팀 결정, 로컬도 AWS RDS가 지원하는 버전에 맞췄습니다 |

<details>
<summary><b>A안과 B안을 그림으로 비교하기</b></summary>
<br />

```mermaid
flowchart LR
    subgraph A[A안, VPC 하나]
        direction TB
        a1[서버1] --> a2[서버2] --> a3[(원장 DB)]
        a1 -.->|보안 그룹 하나로만 막음| a3
    end
    subgraph B[B안, VPC 두 개 + 피어링]
        direction TB
        b1[서버1] ==>|피어링, 서버2 서브넷만| b2[서버2] --> b3[(원장 DB)]
        b1 ~~~ x[원장 DB로 가는<br/>경로 자체가 없음]
    end
```

| 비교 | A안 | B안 (채택) |
|---|---|---|
| 서버1에서 원장 DB까지 막는 겹 | 보안 그룹 1겹 | 라우팅 + 보안 그룹 2겹, 두 군데를 다 틀려야 뚫림 |
| 원장 VPC의 인터넷 게이트웨이 | 함께 씀 | 없음 |
| 비용 | | 피어링 자체는 무료 |
| 나중에 바꾸려면 | B안으로 옮길 때 RDS를 새 VPC에 다시 만들어야 함 | |

11월 검토 때 나온 메시지 큐와 중계 서버(Nginx 허용 목록 + mTLS) 안은 기록으로 남기고, 서버1에서 서버2로의 내부 API 호출을 채택했습니다. 서버1과 서버2 사이 mTLS는 팀 자체 인증 기관으로 만든 인증서로 12월 3일 구현했습니다.

</details>

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 💸 이체는 이렇게 원장에 남습니다

```mermaid
sequenceDiagram
    autonumber
    participant A as 회원 앱
    participant S1 as 서버1 관문
    participant S2 as 서버2 원장
    participant D as DB2 원장
    A->>S1: POST /api/customer/transfers (JWT)
    S1->>S1: 회원 확인, 요청 번호(requestNo) 기록
    Note over S1,S2: 회원 JWT는 넘기지 않고<br/>서비스 신원 + 회원 정보 헤더로 요청
    S1->>S2: POST /internal/ledger/transfers (mTLS)
    S2->>D: SERIALIZABLE 트랜잭션
    S2->>D: 출금 계좌가 동결 중인지, 잔액이 충분한지 확인
    S2->>D: 출금 줄과 입금 줄을 새로 추가
    S2-->>S1: 결과 (같은 requestNo로 다시 와도 같은 결과)
    S1-->>A: 이체 결과
```

| 지키는 것 | 방법 |
|---|---|
| 두 번 이체되지 않게 | 요청 번호(`requestNo`)로 같은 요청은 같은 결과를 돌려줌 |
| 동시에 같은 계좌를 건드려도 맞게 | `SERIALIZABLE` 격리 수준 |
| 기록을 고칠 수 없게 | 원장은 `UPDATE`, `DELETE` 없이 **새 줄을 더하기만** 함 |
| 동결된 계좌에서 돈이 나가지 않게 | 해제되지 않은 동결이 있으면 출금과 이체를 막음 |
| 아무 서버나 원장을 부르지 못하게 | mTLS로 인증서 CN이 `external-server`인 요청만 받음 |

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🚨 이상거래 대응 흐름

```mermaid
stateDiagram-v2
    direction LR
    [*] --> 탐지: 서버3 위험 점수
    탐지 --> 보고: 직원이 사건 확인, 보고서 작성
    보고 --> 동결: 팀장 결재 (마우스 서명)
    동결 --> 소명: 회원이 앱으로 서류 제출
    소명 --> 재소명: 증빙 부족
    재소명 --> 소명
    소명 --> 해제: 거래와 증빙 대조 뒤 승인
    해제 --> [*]
```

- **위험 등급은 서버3의 V2 모델이 정합니다.** 고객 로그 검사를 켜면 V2가 이상으로 판정한 이체만 고객의 과거 거래와 비교해 근거를 따로 기록합니다. 기본은 꺼짐이고 등급과 거래 판정을 바꾸지 않습니다.
- **만든 사람과 승인한 사람은 달라야 합니다.** 동결과 해제 기록에 `registered_by <> approved_by` 제약을 DB에 걸었습니다 (maker-checker).
- **해제도 기록을 고치지 않습니다.** 해제는 새 줄로 남기고, 어떤 동결을 푸는지 `releases_id`로 가리킵니다.

> [!NOTE]
> [소명 검토와 결재](ai-server/explanation/README.md)는 직원 웹의 서버 연동 모드에서 사용할 수 있습니다. 팀장의 해제 승인 후 원장 처리 연동은 남아 있습니다. 승인만으로 계좌 상태가 변경되지는 않습니다.

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 📈 시황 분석과 예측 트레이닝

직원이 장 시작 전에 그날 코스피와 코스닥을 근거와 함께 예측해 내면, 다음 거래일 아침 한국은행 ECOS 종가로 자동 채점하고 AI가 결과와 근거를 견줘 피드백합니다. 예측의 근거가 될 오늘의 이슈는 텔레그램 공개 채널의 시황 글을 임베딩으로 묶어 중요도 Top 20으로 보여 주고, 예측과 트레이닝을 돕는 AI 도우미 챗봇이 도구로 자료를 찾아 답합니다.

```mermaid
flowchart LR
    subgraph 수집[1. 수집]
        TG[텔레그램<br/>공개 채널 글]
        EC[한국은행 ECOS<br/>지수, 외국인 순매수,<br/>환율, 국고채 3년]
        KX[KRX Open API<br/>업종 24개 등락률]
    end
    subgraph 분석[2. 서버3 시황 분석]
        EM[ko-sroberta ONNX<br/>임베딩]
        HD[HDBSCAN<br/>비슷한 글 묶기]
        SC[이슈 점수<br/>Top 20]
        SM[AI 제목, 요약,<br/>업종과 종목 태그]
    end
    subgraph 트레이닝[3. 시황 터미널]
        PR[장 전 예측과 근거<br/>09시 잠금]
        AU[다음 거래일<br/>자동 채점]
        FB[AI 피드백,<br/>근거 이슈 평가]
        AS[AI 도우미<br/>랭그래프 도구 4개]
    end
    TG --> EM --> HD --> SC --> SM --> PR
    EC --> AU
    KX --> FB
    PR --> AU --> FB
    SM --> AS
```

### ⏰ 하루 시간표 (거래일)

| 시각 | 하는 일 | 서버 |
|:---:|---|:---:|
| 06:00 ~ 18:00 | 10분마다 텔레그램 공개 채널의 시황 글 수집 (마지막으로 읽은 회차 10분 전부터) | 서버1 |
| 06:05 ~ 18:05 | 10분마다 하루치 글을 이슈로 묶어 이슈 Top 20 순위를 다시 매김, 새로 생긴 이슈만 AI 요약 | 서버3 시황 |
| 08:00 | ECOS와 KRX에서 전날 지수, 외국인 수급, 업종 등락률 받기, 이어서 예측 자동 채점 | 서버1 |
| 08:40 | 채점이 끝난 예측에 AI 피드백과 근거 이슈 평가 | 서버3 시황 |
| 09:00 | 오늘 예측 잠금 | 서버1 |
| 09:00 ~ 17:30 | 30분마다 늦게 온 ECOS, KRX 값을 다시 받고, 채점과 AI 피드백을 다시 확인 | 서버1 |
| 16:05 | 장 마감 뒤 회차의 이슈를 AI 피드백의 그날 이슈로 씀 | 서버3 시황 |

### 🔎 오늘의 이슈 Top 20은 이렇게 고릅니다

1. 링크만 있는 글, 20자보다 짧은 글, 1,500자보다 긴 여러 주제 요약 글은 뺍니다. 남은 글에서 증권사 머리말, 출처, 면책 문구, 꾸밈 기호를 지웁니다.
2. 글마다 서버3 안의 ko-sroberta ONNX 모델(`jhgan/ko-sroberta-multitask`를 코랩에서 ONNX로 내보냄, 앞 128토큰, 768차원)로 임베딩을 만들고 길이를 1로 맞춥니다. 바깥 API 없이 CPU로 글 200개에 약 40초 걸립니다. 모델 파일이 없으면 서버1을 거쳐 Gemini 임베딩을 씁니다.
3. HDBSCAN(`min_cluster_size=2`, `min_samples=1`)으로 비슷한 글을 이슈로 묶습니다.
4. 이슈마다 아래 점수를 매깁니다. 글이 많을수록, 최근 글일수록, 여러 채널에 걸친 이슈일수록 높습니다. 조회수는 모으지 않아 넣지 않습니다.

$$
\text{recency}_p = 0.5^{ h_p/12}
$$

$$
\text{score}(I) = \Bigl(\sum_{p \in I} \text{recency}_p\Bigr) \times \bigl(1 + 0.5 (c_I - 1)\bigr)
$$

$h_p$는 글이 올라온 뒤 지난 시간, $c_I$는 이슈에 들어간 채널 수입니다. 글의 무게는 12시간마다 절반이 됩니다.

5. 상위 30개(20개 + 예비 10개) 중 앞 회차 후보와 묶은 글이 절반 이상 겹치는 이슈는 앞 회차의 답을 물려받습니다. 나머지 새 이슈만 Gemini에 한 번에 보내 제목, 요약, 관련 업종(KRX 업종 24개 중), 관련 종목(최대 3개), 시장과 관련 있는지, 같은 소식인 앞 이슈 번호를 받습니다. 새 이슈가 없는 회차는 Gemini를 부르지 않습니다.
6. 같은 소식으로 표시된 이슈를 앞 이슈에 합치고 위 점수를 다시 매깁니다. 임베딩이 글 양식(증권사 머리말, 말투)을 크게 봐서 같은 발표가 두 이슈로 갈릴 때가 있기 때문입니다. 그다음 시장과 확실히 무관한 이슈만 뺍니다.
7. 남은 20개를 1등이 100점이 되게 다시 매깁니다. 화면은 앞 회차 순위와 견줘 "새 이슈", "2 오름", "1 내림"을 붙이고, 최신 회차를 보고 있으면 1분마다 새 회차를 확인합니다.

정답을 단 글 쌍 241개로 확인해 보니 같은 이슈 쌍의 유사도는 평균 0.747, 다른 이슈 쌍은 0.471이었습니다.

<details>
<summary><b>🔬 임베딩 모델 비교 실험 펼쳐 보기</b></summary>
<br />

**1차 비교 (12월 3일 글)**

같은 이슈의 글끼리는 가깝게, 다른 이슈의 글끼리는 멀게 놓는 모델을 고르려고, 실제로 모은 글 210개에서 글 쌍 99개(같은 이슈 28쌍, 다른 이슈 71쌍)에 AI가 정답을 달고 비교했습니다. 정답은 어느 모델이 고른 쌍인지 가린 채 달았고, 애매한 10쌍은 뺐습니다. AUC는 복사해 붙인 똑같은 글 쌍을 뺀 94쌍 기준이고, 구간은 부트스트랩 95% 신뢰 구간입니다.

```mermaid
xychart-beta
    title "글 쌍 구분 성능 (AUC, 높을수록 좋음)"
    x-axis ["KURE-v1", "Gemini", "ko-sroberta 128토큰", "ko-sroberta 나눠 평균"]
    y-axis "AUC" 0.5 --> 1
    bar [0.930, 0.915, 0.883, 0.731]
```

| 모델 | AUC [95% 구간] | AP | 같은 이슈 쌍을<br />함께 묶음 | 다른 이슈 쌍을<br />잘못 묶음 | CPU 임베딩 시간<br />(글 210개) |
|---|---|---:|---:|---:|---:|
| KURE-v1 (1024차원) | 0.930 [0.828 ~ 0.990] | 0.879 | 20/28 | 7/71 | 545.4초 |
| Gemini | 0.915 [0.841 ~ 0.969] | 0.808 | **24/28** | 9/71 | 바깥 API |
| ko-sroberta, 128토큰 | 0.883 [0.766 ~ 0.962] | 0.787 | 22/28 | 7/71 | **37.2초** |
| ko-sroberta, 나눠서 평균 | 0.731 [0.584 ~ 0.857] | 0.575 | 18/28 | 6/71 | 93.6초 |

- 위 세 모델의 차이는 통계적으로 의미가 없었습니다. Gemini에서 KURE를 뺀 AUC 차이는 −0.014, 95% 구간은 −0.093 ~ +0.090입니다.
- KURE는 불러오는 데만 605.9초, 메모리 3.42GB가 들어 서버에 올리기 부담스럽습니다. ko-sroberta는 약 0.9GB입니다.
- 글 210개 중 126개가 128토큰에서 잘렸지만, 긴 글이 낀 89쌍에서도 128토큰(0.89)이 나눠 평균(0.76)보다 나았습니다.

**2차 비교 (12월 11일 글을 더하고, 머리말 지우기)**

12월 11일 글 144개에서 글 쌍 160개에 AI가 같은 방법으로 정답을 더 달아, 두 날짜를 합친 241쌍(같은 이슈 50쌍)으로 다시 비교했습니다. 머리말, 출처, 면책 문구를 지운 글(지움)과 원문을 모두 쟀고, 묶음은 서버3과 같은 HDBSCAN 설정으로 셌습니다(복사해 붙인 똑같은 글 쌍까지 넣어 같은 이슈 57쌍, 다른 이슈 191쌍).

| 모델 | 글 | AUC [95% 구간] | AP | 같은 이슈 쌍을<br />함께 묶음 | 다른 이슈 쌍을<br />잘못 묶음 | 묶음 F1 |
|---|---|---|---:|---:|---:|---:|
| **ko-sroberta, 128토큰** | 지움 | 0.903 [0.853 ~ 0.944] | 0.748 | **44/57** | **10/191** | **0.793** |
| ko-sroberta, 128토큰 | 원문 | 0.891 [0.837 ~ 0.936] | 0.718 | 40/57 | 12/191 | 0.734 |
| Gemini | 지움 | 0.919 [0.868 ~ 0.960] | 0.794 | **44/57** | 12/191 | 0.779 |
| Gemini | 원문 | 0.889 [0.833 ~ 0.935] | 0.717 | 43/57 | 16/191 | 0.741 |
| KURE-v1 | 지움 | **0.946** [0.909 ~ 0.974] | **0.838** | 43/57 | 11/191 | 0.775 |
| KoSimCSE | 지움 | 0.916 [0.864 ~ 0.955] | 0.784 | 43/57 | 18/191 | 0.729 |

- 머리말을 지우면 네 모델 모두 AUC가 올랐습니다. ko-sroberta는 +0.012(95% 구간 +0.003 ~ +0.022)로 의미 있는 차이였습니다.
- KURE만 ko-sroberta보다 AUC가 의미 있게 높았지만(+0.043, 구간 +0.015 ~ +0.076), 실제로 묶어 보면 F1은 ko-sroberta가 가장 높았고 KURE는 서버에 올리기 무겁습니다.
- 제목에 무게 더 주기, TF-IDF 섞기, HDBSCAN 설정 바꾸기(`min_cluster_size` 2 ~ 4, `min_samples` 1 ~ 3, eom과 leaf)도 시험했지만 지금 설정(2, 1, eom)보다 나은 것이 없었습니다.
- 최종 모델은 머리말을 지운 글에 ko-sroberta 128토큰입니다. 코랩에서 ONNX(440MB)로 내보내 PyTorch 모델과 코사인 0.999999, 같은 점수(AUC 0.903, F1 0.793)를 확인했고, 서버3 시황 안에서 CPU로 글 210개에 약 37초 걸립니다.

</details>

### 🎯 예측은 이렇게 채점합니다

```mermaid
pie showData
    title 예측 채점 배점 (100점)
    "코스피 방향" : 30
    "코스피 범위" : 20
    "코스닥 방향" : 30
    "코스닥 범위" : 20
```

| 항목 | 맞힌 것으로 보는 기준 |
|---|---|
| 방향 | 등락률의 절댓값이 0.20%보다 작으면 보합. 등락률은 앞 거래일과 대상일의 ECOS 종가로 계산해 소수 둘째 자리로 맞춤 |
| 범위 | 실제 등락률이 낸 범위 안(끝 포함)에 들면, 범위가 좁을수록 점수가 큼 (아래 식) |
| 총점 | 네 항목의 합, 소수 첫째 자리 반올림. 대상일 ECOS 값이 오면 채점함 |

$$
P_{\text{range}} = P_{\max} \times \frac{6 - \min(\max(w, 1), 6)}{6 - 1}
$$

$w$는 범위 폭(%p)입니다. 폭이 1%p 이하면 만점, 6%p 이상이면 0점입니다. 두 기준은 써 보면서 조정할 임시 값입니다.

- **입력 규칙**: 코스피와 코스닥마다 방향(상승, 보합, 하락)과 등락률 범위(±30% 안, 아래 ≤ 위)를 내고, 근거 글(2,000자까지)과 근거 이슈 1 ~ 5개(1번이 핵심 근거)를 고릅니다. 대상일 09시 전까지는 다시 제출해 고칠 수 있습니다.
- **AI 피드백**: 채점 뒤 AI가 예측과 실제 결과를 견준 피드백 글을 씁니다. 100점과는 따로 봅니다. 전문가 정답으로 AI 판정의 정확도를 잴 수 없어서, AI 판정을 믿게 만드는 대신 누르면 확인할 수 있는 출처를 붙이고 출처로 확인되지 않는 문장은 저장하지 않습니다.
  - 피드백 문장마다 출처 번호(ECOS 등락률, 채점, KRX 업종 등락률, 텔레그램 원문, 그날 이슈)를 달고, 서버3이 없는 출처 번호와 출처에 없는 숫자를 검사해 한 번 다시 묻고 그래도 틀린 문장은 뺍니다.
  - 근거 이슈마다 대상일 장 시작 뒤 같은 일을 다룬 글(ONNX 유사도 0.65 이상 후보 중 AI가 고른 글)이 있으면 "후속 글 있음"과 원문 링크를 보여 주고, 없으면 "후속 글 없음"으로 둡니다(안 일어났다고 단정하지 않음). 그 글이 움직임의 이유로 말했을 때만 "원인 언급"입니다.
  - 관련 업종의 그날 등락률과 코스피 대비 차이를 코드가 계산해 숫자로 보여 줍니다(원인이 아니라 같은 날 움직임).
  - 예측마다 검사 기록(문장 수, 뺀 문장, 다시 물은 횟수, 처음 답의 틀린 출처와 숫자)을 남겨 사람 정답 없이도 자동 지표로 봅니다.
- **AI 도우미**: 이슈 찾기, 시장 값 보기, 내 예측과 피드백, 채점 규칙 4개 도구로 자료를 찾아 답합니다. 방향과 범위를 대신 정해 주지 않고, 종목을 사고팔라는 질문에는 답하지 않습니다. 대화는 저장하지 않습니다.

> [!NOTE]
> 업종 등락률은 한국거래소 통계정보(KRX Open API)입니다. 이용 약관에 따라 회원 앱에는 내보내지 않고 직원 화면에서만 씁니다.

### 🔐 시황 터미널은 초대한 직원만

- 시황 사용자(`market.analyst`)는 사번으로 직원(`public.employee`)과 이어집니다. 시황 관리자가 초대한 직원만 시황 주소를 쓸 수 있고, 관리 화면(T6)의 등록 6개는 관리자만 씁니다.
- 업무 화면 머리글의 **시황 터미널** 버튼은 초대한 직원에게만 보입니다(`GET /api/staff/market/me`가 200). 시황 머리글에는 업무 포털로 돌아가는 링크가 있습니다.
- 초대하지 않은 직원이 `/market`을 열면 403 대신 "시황 관리자에게 초대를 요청해 주세요" 안내와 문의할 관리자의 이름과 사번을 봅니다.

### 🧪 시황 샘플 자료

`external-server/src/main/resources/db/init2.sql` 끝의 시황 구역이 시황 표 14개와 2026년 1년치 샘플을 넣습니다.

| 자료 | 개수 |
|---|---:|
| 텔레그램 채널 / 글 | 22곳 / 56,643개 |
| 작업 회차 | 1,654개 |
| 이슈 / 원문 연결 | 9,799개 / 32,569개 |
| ECOS, KRX 지표 | 6,907개 |
| 휴장일 | 34개 |
| 예측 (채점, AI 근거 평가, AI 피드백 포함) | 236개 |

- 시황 사용자는 `TEST-001`(관리자) 한 명만 초대해 두었습니다. 다른 TEST 직원으로 들어가면 초대 요청 안내를 봅니다.
- 이슈 요약과 AI 피드백 글을 미리 채워 두어 init2를 돌려도 LLM을 부르지 않습니다.
- 시황 샘플 때문에 init2.sql이 약 85MB입니다. pgAdmin에 복사해 붙이기보다 `psql -f`로 실행합니다.

**진행 상황**

- [x] ECOS, KRX, 텔레그램 수집기 시험 (공개 채널 22곳에서 하루 약 280개 글)
- [x] 임베딩과 HDBSCAN 이슈 묶기, Top 20 점수, AI 요약
- [x] 임베딩 모델 비교 실험 2번 (정답 쌍 241개)
- [x] 수집을 서버1로 옮기고, 시황 분석은 서버3(`ai-server/market`)에서 인터넷 없이 돌리기
- [x] 서버1 시황 내부 API와 채점 스케줄러
- [x] 예측 제출과 자동 채점, AI 피드백과 근거 평가
- [x] AI 도우미 챗봇 (랭그래프 에이전트, 도구 4개)
- [x] 임베딩 모델 확정 (ko-sroberta, 코랩에서 ONNX로 내보내 서버3 안에서 실행)
- [x] 서버1과 서버3 시황을 Redis로만 잇기 (작업 큐, 요청과 답)
- [x] 이슈 Top 20을 거래일 06:05 ~ 18:05 10분마다 다시 매기기 (앞 회차 답 물려받기, 순위 변화 표시)
- [x] 초대한 직원만 시황 터미널에 들어가기 (업무 화면 버튼, 초대 요청 안내)
- [x] 2026년 1년치 시황 샘플을 init2.sql에

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🔥 트러블슈팅

| 문제 | 해결 | 결과 |
|---|---|---|
| AI 요약 결과의 JSON이 5번 중 2번 깨져 저장에 실패 | 응답 형식을 스키마(`responseSchema`)로 지정하고, 깨지면 3번까지 다시 요청 | 8번 중 8번, 4번 중 4번 성공 |
| 임베딩 요청이 분당 100건 한도에 걸림 | 90개씩 나눠 보내고 61초 쉬기, 429 응답은 3번까지 다시 시도 | 한 번 도는 데 약 3분, 실패 없음 |
| 증권사 머리말, 출처, 면책 문구 때문에 양식이 같은 글끼리 가깝게 잡힘 | 임베딩 전에 머리말과 꾸밈 기호를 지움 | 묶음 F1 0.734에서 0.793으로 (ko-sroberta, 정답 쌍 241개) |
| Gemini 임베딩은 한도 때문에 기다리는 시간이 길고 바깥 API에 기댐 | ko-sroberta를 코랩에서 ONNX로 내보내 서버3 안에서 돌림 | 글 144개 임베딩 약 25초, 키와 인터넷 없이 돎 |
| 이슈 30개 중 종목 태그가 6개에만 붙음 | 종목 태그 프롬프트 문구를 다시 씀 | 19개에 붙음 |
| 국고채 3년 금리는 소수 셋째 자리까지 있음 | `indicator.value`를 `decimal(14,3)`으로 넓힘 | 값이 잘리지 않음 |
| 로컬 PostgreSQL 19는 AWS RDS가 아직 지원하지 않음 | 팀 모두 17.12로 맞춤 | 배포할 때 버전 차이 없음 |

> [!WARNING]
> 아직 남은 문제: 한 주제가 두 이슈로 나뉘는 경우가 있고, AI 요약에서 회사 이름에 가끔 오타가 납니다.

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🗄 데이터베이스

PostgreSQL DB 3개, 표 44개입니다. DB 번호는 서버 번호와 같습니다.

| DB | 쓰는 서버 | 표 | 담는 것 |
|---|---|---:|---|
| DB1 서비스 | 서버1 | 25 | 회원 앱, 직원 업무(사건, 소명, 보고서, 결재), 직원과 보안, DB2 사본 |
| DB2 원장 | 서버2 | 5 | 회원, 회원 정보 이력, 계좌, 거래, 동결과 해제 |
| 시황 DB | 서버1 | 14 | 채널, 원문, 이슈, 시장 값, 예측, 채점, AI 피드백 평가와 출처, 검사 기록 |

```mermaid
erDiagram
    member ||--o{ profile : "정보 변경 이력"
    member ||--o{ account : "보유"
    account ||--o{ ledger : "거래"
    account ||--o{ restriction : "동결과 해제"
    restriction |o--o| restriction : "해제 대상"

    member {
        bigint member_id PK
        varchar member_no UK "M-로 시작"
        varchar name
        date birth_date
    }
    account {
        bigint account_id PK
        varchar account_no UK
        bigint member_id FK
        varchar product_type
    }
    ledger {
        bigint entry_id PK
        varchar tx_no UK
        bigint account_id FK
        varchar entry_type "입금, 출금, 이체입금, 이체출금"
        decimal amount "0보다 큼"
        decimal balance_after "0 이상"
    }
    restriction {
        bigint restriction_id PK
        bigint account_id FK
        varchar action "동결, 해제"
        varchar case_no
        bigint releases_id FK
        varchar registered_by
        varchar approved_by "registered_by와 달라야 함"
    }
```

<details>
<summary><b>시황 DB 관계 펼쳐 보기</b></summary>
<br />

```mermaid
erDiagram
    channel ||--o{ message : "게시"
    run ||--o{ message : "수집"
    run ||--o{ issue : "이슈 묶기"
    issue ||--|{ citation : "묶음"
    message ||--o{ citation : "포함"
    run ||--o{ indicator : "시장 값"
    issue ||--o{ basis : "인용"
    analyst ||--o{ prediction : "예측"
    prediction ||--|{ basis : "근거"
    basis ||--o| evaluation : "AI 평가"
    prediction ||--o{ score : "채점"
    prediction ||--o{ footnote : "피드백 출처"
    issue ||--o{ footnote : "출처 이슈"
    message ||--o{ footnote : "후속 글"
    prediction ||--o| quality : "피드백 검사"
```

</details>

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🧰 기술 스택

| 분야 | 사용 기술 |
|---|---|
| 서버1, 서버2 | ![Java](https://img.shields.io/badge/Java_17-007396?style=flat-square&logo=openjdk&logoColor=white) ![Spring Boot](https://img.shields.io/badge/Spring_Boot_4.2-6DB33F?style=flat-square&logo=springboot&logoColor=white) ![Spring Security](https://img.shields.io/badge/Spring_Security-6DB33F?style=flat-square&logo=springsecurity&logoColor=white) ![JPA](https://img.shields.io/badge/Spring_Data_JPA-59666C?style=flat-square&logo=hibernate&logoColor=white) ![JWT](https://img.shields.io/badge/JWT-000000?style=flat-square&logo=jsonwebtokens&logoColor=white) ![mTLS](https://img.shields.io/badge/mTLS-4B5563?style=flat-square) |
| 서버3 | ![Python](https://img.shields.io/badge/Python_3.12-3776AB?style=flat-square&logo=python&logoColor=white) ![FastAPI](https://img.shields.io/badge/FastAPI-009688?style=flat-square&logo=fastapi&logoColor=white) ![scikit-learn](https://img.shields.io/badge/scikit--learn_HDBSCAN-F7931E?style=flat-square&logo=scikitlearn&logoColor=white) ![ONNX Runtime](https://img.shields.io/badge/ONNX_Runtime-005CED?style=flat-square&logo=onnx&logoColor=white) ![LangGraph](https://img.shields.io/badge/LangGraph-1C3C3C?style=flat-square&logo=langchain&logoColor=white) ![Gemini](https://img.shields.io/badge/Gemini-8E75B2?style=flat-square&logo=googlegemini&logoColor=white) |
| 데이터 | ![PostgreSQL](https://img.shields.io/badge/PostgreSQL-4169E1?style=flat-square&logo=postgresql&logoColor=white) ![Redis](https://img.shields.io/badge/Redis-DC382D?style=flat-square&logo=redis&logoColor=white) |
| 앱과 웹 | ![Flutter](https://img.shields.io/badge/Flutter-02569B?style=flat-square&logo=flutter&logoColor=white) ![React](https://img.shields.io/badge/React_19-61DAFB?style=flat-square&logo=react&logoColor=black) ![Vite](https://img.shields.io/badge/Vite-646CFF?style=flat-square&logo=vite&logoColor=white) |
| 인프라 | ![AWS](https://img.shields.io/badge/AWS_VPC_EC2_RDS_S3-FF9900?style=flat-square) ![Nginx](https://img.shields.io/badge/Nginx-009639?style=flat-square&logo=nginx&logoColor=white) |
| 외부 연동 | ![Solapi](https://img.shields.io/badge/Solapi_문자-4B5563?style=flat-square) ![ECOS](https://img.shields.io/badge/한국은행_ECOS-4B5563?style=flat-square) ![KRX](https://img.shields.io/badge/KRX_Open_API-4B5563?style=flat-square) |
| 설계와 협업 | ![Figma](https://img.shields.io/badge/Figma-F24E1E?style=flat-square&logo=figma&logoColor=white) ![GitHub](https://img.shields.io/badge/GitHub-181717?style=flat-square&logo=github&logoColor=white) |

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🚧 진행 상황

```mermaid
timeline
    title Fink! 진행 기록 (2026)
    11-25 : 아키텍처 설계 시작
    11-26 : Figma 화면 33개 : 첫 ERD
    11-27 : 백엔드 로직 먼저로 계획 다시 세움 : 원장은 서버2만 만지기로
    11-30 : B안 VPC 두 개 확정 : ALB 대신 Nginx
    12-01 : 서버4 시황 추가 : PostgreSQL 결정, 표 45개 : ECOS, KRX, 텔레그램 수집 시험
    12-02 : 시황 모듈 첫 커밋
    12-03 : 인터넷은 서버1만 : 서버1과 서버2 mTLS : 임베딩 모델 비교
    12-04 : 실제 폰에서 앱 시험 : 계좌 개설 8단계 : 화면 70개
    12-05 : 회원 앱 50개 화면과 직원 웹 코드
```

<details>
<summary><b>기능별 상태 펼쳐 보기</b></summary>
<br />

**main에 합쳐진 것**
- [x] 회원 로그인 (기기 + 간편 비밀번호, 5번 틀리면 잠금), JWT
- [x] 가입용 문자 인증 (Redis에 3분 보관, 30초 재전송 대기)
- [x] 감사 로그 AOP, 요청 기록 필터 (`X-Request-Id`)
- [x] 입출금과 이체 API, 서버2 원장 API (SERIALIZABLE, 요청 번호로 중복 방지, 추가만 하는 원장, 동결 계좌 출금 차단)
- [x] 서버1과 서버2 사이 mTLS, 개발용 인증서 만드는 스크립트
- [x] 시황 수집(서버1)과 이슈 묶기(서버3 시황)
- [x] 시황 예측과 자동 채점, AI 피드백, AI 도우미
- [x] Flutter 회원 앱 50개 화면, React 직원 웹 12개 화면과 시황 8개 화면
- [x] AWS VPC, 서브넷 6개, 라우팅 표 3개, 인터넷 게이트웨이

**각자 브랜치에서 진행 중**
- [ ] 회원가입 완료, 계좌 개설, 신분증 OCR

**앞으로**
- [ ] 서버3 이상거래 탐지와 OCR 모델
- [x] 소명 요청·재제출, 직원 검토, 보고서 상신, 팀장 승인·반려 API
- [ ] 동결·해제 원장 실행 연동
- [ ] EC2, VPC 피어링, RDS, S3
- [ ] DB2에서 DB1로 1분마다 사본, 00시 대사 (계좌별 건수와 금액 합계)

</details>

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## ▶️ 실행 방법

> [!CAUTION]
> 비밀값(DB 비밀번호, JWT 키, 문자와 외부 API 키)은 저장소에 올리지 않습니다. `application.properties`와 `.env`는 예시 파일을 복사해 각자 채웁니다.

**준비물**: JDK 17, PostgreSQL, Redis, OpenSSL, Python 3.12 (앱과 웹은 Node 22.13 이상, Flutter 3.47 이상)

**1. 개발용 인증서 만들기** (서버1과 서버2는 인증서가 없으면 켜지지 않습니다)

```powershell
powershell -File scripts\make-dev-certs.ps1    # 기본 위치 C:\fink-certs, 경로는 영문만
```

**2. 서버 설정**

```bash
cp external-server/src/main/resources/application.properties.example external-server/src/main/resources/application.properties
cp internal-server/src/main/resources/application.properties.example internal-server/src/main/resources/application.properties
```

<details>
<summary><b>채워야 하는 키 펼쳐 보기</b></summary>
<br />

| 서버 | 키 |
|---|---|
| 서버1 | `spring.datasource.*`, `spring.data.redis.host/port`, `jwt.secret`, `sms.api-key`, `sms.api-secret`, `sms.from`, `spring.ssl.bundle.pem.internal.*`, `internal.url` |
| 서버2 | `spring.datasource.*` (PostgreSQL, 서버1과 다른 DB), `server.ssl.bundle`, `server.ssl.client-auth=need`, `spring.ssl.bundle.pem.server2.*` |
| 이체 기능 | `fink.ledger.client.enabled`, `fink.ledger.client.base-url`, `fink.ledger.client.service-secret`, `fink.ledger.store.enabled` |
| 서버1 시황 | `market.ecos.api-key`, `market.krx.api-key`, `market.telegram.enabled`, `market.gemini.api-key`, `ai.jobs.redis.url` |
| 서버3 `ai-server/.env` | `AI_JOBS_REDIS_URL` (서버1 `ai.jobs.redis.url` 과 같은 Redis). 틀은 `ai-server/.env.example` |
| 고객 로그 검사 (선택, 기본 꺼짐, V2 이상 탐지 거래만) | 서버1과 서버3 모두 `FDS_SHADOW_ENABLED=true` |

</details>

**3. 서버 켜기**

```bash
# Redis를 켠 뒤
cd internal-server && ./gradlew bootRun    # 서버2 https://localhost:8081
cd external-server && ./gradlew bootRun    # 서버1 http://localhost:8080
```

```powershell
# 서버3 분석 (시황 포함) http://127.0.0.1:8000
cd ai-server
py -3.12 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe start.py
```

`start.py`는 `AI_JOBS_REDIS_URL`이 있으면 `job_worker.py`도 함께 켭니다. 고객 로그 검사는 V2가 이상으로 판정한 이체만 고객의 과거 거래와 비교해 근거를 남기며, 켜도 거래 판정은 바뀌지 않습니다. 켜고 확인하는 방법은 [FDS 실행 가이드](docs/fds-shadow-guide.md)에 있습니다.

**4. 원장 통합 시험** (임시 PostgreSQL을 띄워 두 서버의 테스트를 돌리고 서버까지 켜 봄)

```powershell
py -3.12 -u internal-server/src/test/ledger-local/run.py
```

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 📁 폴더 구조

```
regular-project-2/
├─ external-server/      서버1 관문 (Spring Boot)
│  └─ src/main/java/external/
│     ├─ auth/  otp/  sms/     로그인, 문자 인증
│     ├─ security/             JWT, Spring Security
│     ├─ transfer/             입출금과 이체, 원장 호출
│     ├─ config/               서버2로 가는 mTLS 클라이언트
│     ├─ market/               시황 수집, 예측과 채점, 서버3 시황 연결
│     └─ common/               감사 로그, 요청 기록, 오류 코드
├─ internal-server/      서버2 원장 (Spring Boot)
│  ├─ src/main/java/internal/{ledger,member,security}
│  ├─ src/main/resources/db/init.sql    원장 DB 표와 샘플 데이터
│  └─ LEDGER-API.md                      원장 API 설계와 실행 안내
├─ ai-server/            서버3 분석 (FastAPI, market/ 은 시황 분석)
├─ infra/                AWS 망 문서
└─ scripts/              개발용 인증서 만드는 스크립트
```

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🤝 협업 규칙

| 항목 | 규칙 |
|---|---|
| 브랜치 | 사람마다 자기 브랜치, 정리되면 `main`으로 합침 |
| 커밋 | `feat(대상): 내용`, `fix`, `refactor`, `docs`, `chore` 머리말과 고친 클래스나 파일 이름 |
| 작업 번호 | 인프라 `INFRA-00 ~ 07`, 원장 API `API-01 ~ 08`, 화면 회원 M, 직원 S, 시황 T |
| 비밀값 | 키는 서버1의 환경 변수에만, 저장소에는 예시 파일만 |

```mermaid
pie showData
    title main 커밋 종류 (합치기 커밋 제외)
    "feat" : 63
    "chore" : 11
    "docs" : 9
    "refactor" : 8
    "fix" : 8
```

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 👥 팀

| 이름 | 맡은 일 |
|---|---|
| [박현민](https://github.com/hyeon9654) | 저장소 관리, AWS 인프라와 배포, 서버1 이체와 서버2 원장 API |
| seokam36 | 서버1 인증(JWT)과 문자 인증, 감사 로그, 서버1과 서버2 mTLS, 회원가입, 계좌 개설 |
| [안병준](https://github.com/abjsky1) | 서버 4대 분리 아키텍처와 DB 설계(표 45개), 서버4 시황 분석(수집, 이슈 묶기, 채점 설계), Figma 화면 설계, 회원 앱과 직원 웹 화면 |
| hsyonii | 원장 DB 표와 샘플 데이터 |
| 팀원 | 서버3 이상거래 탐지 |

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>
