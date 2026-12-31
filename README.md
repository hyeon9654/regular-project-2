<a id="readme-top"></a>

<div align="center">

<img src="https://capsule-render.vercel.app/api?type=waving&color=0:D5006D,100:3D0026&height=220&section=header&text=Fink!&fontSize=80&fontColor=ffffff&fontAlignY=38&desc=%EC%9D%B4%EC%83%81%EA%B1%B0%EB%9E%98%20%ED%83%90%EC%A7%80%EB%B6%80%ED%84%B0%20%EC%86%8C%EB%AA%85%2C%20%EA%B2%B0%EC%9E%AC%EA%B9%8C%EC%A7%80%20AI%EB%A1%9C%20%EC%9E%87%EB%8A%94%20%EC%9D%80%ED%96%89%20%ED%86%B5%ED%95%A9%20%EC%97%85%EB%AC%B4%20%ED%94%8C%EB%9E%AB%ED%8F%BC&descAlignY=60&descSize=20&animation=fadeIn" width="100%" alt="Fink!, 이상거래 탐지부터 소명, 결재까지 AI로 잇는 은행 통합 업무 플랫폼" />

**이상거래 탐지부터 소명 대조, 결재, 계좌 동결과 해제까지 AI와 업무 자동화로 잇고,<br />직원이 장 전에 낸 시황 예측을 실제 시장 결과로 자동 채점하는 트레이닝까지 담은 은행 통합 업무 플랫폼**

![기간](https://img.shields.io/badge/기간-2026.11.24_~_12.28-0F172A?style=flat-square)
![팀](https://img.shields.io/badge/팀-5명-2563EB?style=flat-square)
![Last commit](https://img.shields.io/github/last-commit/hyeon9654/regular-project-2?style=flat-square&label=마지막%20커밋)
![커밋](https://img.shields.io/badge/커밋-923개-D5006D?style=flat-square)

<img src="https://skillicons.dev/icons?i=java,spring,postgres,redis,python,fastapi,sklearn,flutter,react,vite,aws,nginx,grafana,figma&perline=7" alt="기술 아이콘" />

</div>

<br />

> [!IMPORTANT]
> Fink!는 금융회사의 내부망과 외부망 분리, 접근 통제를 AWS 위에서 **흉내 내 보는 교육용 프로젝트**입니다. 실제 물리적 망 분리가 아니라 VPC와 서브넷, 보안 그룹으로 나눈 논리적 분리입니다. 고객, 계좌, 거래는 모두 가상 데이터입니다.

> [!NOTE]
> **AWS 배포는 2026-12-29에 종료했습니다.** 12-26부터 발표일인 12-28까지 운영했고, 지금은 서버와 DB를 모두 지워 직원 웹 주소, 회원 앱 연결, 앱 내려받기 QR이 열리지 않습니다. 화면은 [화면](#-화면)에서 볼 수 있고, 직접 켜 보려면 [실행 방법](#%EF%B8%8F-실행-방법)을 따라 주세요.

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
8. [직원 업무 AI 도우미](#-직원-업무-ai-도우미)
9. [마이너스통장](#-마이너스통장)
10. [시황 분석과 예측 트레이닝](#-시황-분석과-예측-트레이닝)
11. [트러블슈팅](#-트러블슈팅)
12. [데이터베이스](#-데이터베이스)
13. [기술 스택](#-기술-스택)
14. [진행 상황](#-진행-상황)
15. [실행 방법](#%EF%B8%8F-실행-방법)
16. [폴더 구조](#-폴더-구조)
17. [협업 규칙](#-협업-규칙)
18. [팀](#-팀)

</details>

<br />

## 👀 한눈에 보기

<table>
<tr>
<td align="center" width="25%"><h3>서버 3대</h3>관문, 원장, AI 분석으로<br />역할과 망을 나눔</td>
<td align="center" width="25%"><h3>들어오는 문 1곳</h3>인터넷에서 들어오는 요청은<br />서버1만 받음</td>
<td align="center" width="25%"><h3>DB 표 51개</h3>서비스 23, 원장 14, 시황 14<br />(여신 전용 DB는 따로)</td>
<td align="center" width="25%"><h3>화면 81개</h3>회원 앱 60, 직원 웹 13,<br />시황 터미널 8</td>
</tr>
</table>

| 사용자 | 하는 일 |
|---|---|
| 👤 회원 (Flutter 앱) | 문자 인증으로 가입, 신분증과 얼굴 확인으로 계좌 개설, 입출금과 이체, 새 기기 등록, 내 정보 수정, 이상거래 알림과 소명 서류 제출, 마이너스통장 신청과 이용 |
| 🧑‍💼 사원 (등록된 PC의 웹) | 이상거래 사건 맡기, 소명 요청, 소명 서류와 거래 대조, 보고서 작성과 결재 상신, 업무 AI 도우미에게 묻기 |
| 👔 팀장 | 보고서 승인과 반려(마우스 서명), 직원 PC 등록과 해지, 접속 기록과 감사 로그 확인 |
| 📈 초대받은 직원 (시황 터미널) | 오늘의 이슈 Top 20 확인, 장 시작 전 시황 예측 제출, 자동 채점과 AI 피드백, AI 도우미에게 묻기 |

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 📸 화면

> [!NOTE]
> 최신 `main` 코드(12월 28일)를 예시 데이터로 띄워 찍은 화면입니다. 이름, 계좌, 금액은 모두 가상입니다.
> 서버에 연결하면 소명 검토와 결재 화면은 다른 모습으로 나옵니다. 직원 웹은 설정으로 예시 모드와 서버 연결 모드를 고릅니다([실행 방법](#%EF%B8%8F-실행-방법)).

### 👤 회원 앱

<table>
<tr>
<td width="25%" valign="top" align="center">
<img src="front/screenshots/app-home.png" width="100%" alt="홈 화면" />
<br /><b>홈</b><br />
<sub>잔액과 최근 거래, 입출금과 이체, 마이너스통장</sub>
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
<sub>처리할 사건과 처리 현황, 업무 도우미</sub>
</td>
<td width="50%" valign="top" align="center">
<img src="front/screenshots/web-alert-detail.png" width="100%" alt="이상거래 상세 보고 화면" />
<br /><b>이상거래 상세 보고</b><br />
<sub>탐지 근거, 관련 거래, 처리 단계</sub>
</td>
</tr>
<tr>
<td width="50%" valign="top" align="center">
<img src="front/screenshots/web-evidence.png" width="100%" alt="소명서류 확인 화면" />
<br /><b>소명서류 확인</b><br />
<sub>회원이 낸 서류와 거래를 항목별로 대조</sub>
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
<img src="front/screenshots/web-pcs.png" width="100%" alt="등록 PC와 접속 기록 화면" />
<br /><b>등록 PC와 접속 기록 (팀장)</b><br />
<sub>새 PC 인증서 발급과 해지, 접속 기록, 감사 로그</sub>
</td>
</tr>
<tr>
<td width="50%" valign="top" align="center">
<img src="front/screenshots/web-market.png" width="100%" alt="시황 터미널 오늘 화면" />
<br /><b>시황 터미널, 오늘</b><br />
<sub>시장 값, 이슈 요약, 내 예측과 최근 점수</sub>
</td>
<td width="50%" valign="top" align="center">
<img src="front/screenshots/web-market-review.png" width="100%" alt="시황 터미널 채점과 AI 피드백 화면" />
<br /><b>시황 터미널, 채점과 AI 피드백</b><br />
<sub>예측 점수와 출처가 달린 AI 피드백</sub>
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
      가입과 문자 인증
      신분증과 얼굴로 계좌 개설
      입출금과 이체
      알림과 소명 제출
      마이너스통장
    직원 웹
      이상거래 사건
      소명 대조와 결재
      업무 AI 도우미
      거래내역 조회
      PC 등록과 감사 로그
      여신 심사
    시황 터미널
      오늘의 이슈 Top 20
      장 전 예측 09시 잠금
      자동 채점과 복기
      AI 피드백과 AI 도우미
    보안
      망 분리
      PC 인증서와 문자 인증
      서버 사이 mTLS와 Redis 큐
      감사 로그
      원장은 추가만
```

| 디렉터리 | 서버 | 하는 일 | 로컬 포트 |
|---|---|---|---|
| `external-server` | **서버1, 관문** (Spring Boot) | 회원과 직원 API, 인터넷 요청을 받는 유일한 서버. 신분증 읽기(Google Vision), 얼굴 비교(AWS Rekognition), 문자, 시황 수집 | 8080 |
| `internal-server` | **서버2, 원장** (Spring Boot) | 회원, 계좌, 거래, 동결과 해제 기록. Redis 큐에서 일을 꺼내 처리하고, 이체와 여신 자금은 mTLS로 서버1에서만 받음 | 8081 |
| `ai-server` | **서버3, AI** (FastAPI + Redis 일꾼) | 이상거래 판정(LightGBM), 소명 서류 OCR과 대조, 직원 업무 도우미, 시황 이슈 묶기와 AI 피드백 | 8000 |
| `credit-extension` | **여신** (Spring Boot + Python) | 마이너스통장 신청, 심사, 약정, 이자, 분석. 전용 DB를 따로 씀 | 18080 |
| `front` | 화면 | 회원 앱(`member-app`, Flutter), 직원 웹과 시황 터미널(`staff-web`, React) | 4000, 5173 |
| `deploy` | AWS 배포 | CloudFormation 템플릿, 서버 설치와 업데이트 스크립트, Nginx, 로그 수집 설정 | |

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🧱 아키텍처

> [!NOTE]
> **원칙 세 가지**
> 1. 인터넷에서 들어오는 요청은 **서버1 하나**만 받습니다. 직원도 원장 서버나 원장 DB에 바로 붙지 않습니다.
> 2. 원장(서버2, DB2)은 **인터넷 길이 없는 프라이빗 서브넷**에 둡니다. 서버2는 Redis 큐에서 일을 꺼내 가고, 비밀번호가 필요한 이체와 여신 자금만 서버1의 인증서를 확인한 mTLS로 받습니다.
> 3. AI 서버(서버3)는 **들어오는 문이 없습니다.** 서버1과 Redis 큐로만 주고받습니다. 업무 도우미와 소명 OCR이 Gemini와 Google Vision을 부르려고 나가는 인터넷은 씁니다.

아래는 `deploy/aws/fink-stack.yaml`의 배포 구조입니다.

```mermaid
flowchart LR
    APP[회원 앱<br/>Flutter]
    WEB[직원 웹, 시황 터미널<br/>등록된 PC의 React]
    CDN[CloudFront<br/>고객 API만 통과]

    subgraph VPC[AWS VPC]
        subgraph PUB[퍼블릭 서브넷]
            S1[서버1 관문<br/>Nginx + Spring Boot<br/>여신 서버와 여신 DB]
            S3[서버3 AI<br/>Redis 일꾼, Ollama<br/>들어오는 문 없음]
        end
        subgraph PRI[프라이빗 서브넷, 인터넷 길 없음]
            RD[(Redis<br/>ElastiCache)]
            S2[서버2 원장<br/>Spring Boot]
            DB1[(DB1 서비스, 시황)]
            DB2[(DB2 원장)]
        end
    end

    EXT1[문자, Google Vision,<br/>Rekognition, S3,<br/>텔레그램, ECOS, KRX, Gemini]
    EXT2[Gemini,<br/>Google Vision]

    APP -->|HTTPS| CDN --> S1
    WEB -->|HTTPS + PC 인증서| S1
    S1 --> EXT1
    S1 --> DB1
    S1 <-->|원장 큐, AI 작업 큐| RD
    RD <-->|원장 큐| S2
    RD <-->|AI 작업 큐| S3
    S1 ==>|이체, 여신 자금 mTLS| S2
    S2 --> DB2
    S3 -->|업무 도우미 전용 계정| DB1
    S3 --> EXT2
```

### 서버1과 서버2는 두 길로 이야기합니다

| 길 | 쓰는 일 | 이유 |
|---|---|---|
| **Redis 스트림 큐** (`stream:ledger`) | 가입, 계좌 개설, 내 정보, 잔액과 거래 조회, 입금과 출금, 동결과 해제 | 서버2가 요청을 직접 받지 않고 꺼내 갑니다. 서버2가 처리하다 꺼져도 30초 뒤 다른 일꾼이 이어받습니다 |
| **mTLS HTTP** | 이체 실행(`POST /internal/ledger/transfers`), 여신 자금 | 이체 계좌 비밀번호를 Redis에 남기지 않습니다. 인증서 CN이 `external-server`인 요청만 받고, 나머지 HTTP는 모두 막습니다 |

- 조회처럼 다시 눌러도 되는 일은 5초 안에 답이 없으면 503으로 끝냅니다(`ask`). 계좌 개설과 입출금처럼 꼭 처리돼야 하는 일은 큐에 남겨 두고 나중에 결과를 확인합니다(`submit`).
- 큐로 보내는 입출금 요청은 계좌 비밀번호까지 통째로 AES-GCM으로 암호화합니다.
- 자세한 설명은 [Redis 스트림 큐](docs/redis-queue.md)와 [AI 작업 큐](docs/ai-job-queue.md)에 있습니다.

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🧭 아키텍처 결정 기록

**서버 한 대에 역할 하나**, 그리고 11월 27일 검토에서 나온 **직원이 원장 DB를 바로 건드리면 안 된다**는 의견에서 출발했습니다. 만들면서 바뀐 결정은 바뀐 내용까지 적었습니다.

| 고민 | 후보 | 고른 것 | 이유와 바뀐 점 |
|---|---|---|---|
| 원장을 어떻게 떼어 놓을까 | VPC 하나에 서브넷 나누기, VPC 두 개와 피어링 | **VPC 하나, 원장은 프라이빗 서브넷** | 설계 때는 VPC 두 개와 피어링을 골랐지만(11-30), 배포 템플릿(12-26)은 VPC 하나에 서브넷과 보안 그룹으로 나눕니다 |
| 서버1과 서버2는 어떻게 주고받을까 | 내부 API + mTLS, 메시지 큐 | **Redis 스트림 큐, 이체와 여신 자금만 mTLS** | 처음에는 모두 mTLS API였습니다(12-03). 원장 서버가 요청을 직접 받지 않도록 큐로 옮겼고(12-10 ~ 18), 비밀번호를 Redis에 두지 않으려고 이체만 mTLS로 보냅니다 |
| 인터넷은 어디서 쓸까 | 서버1만, 서버3도 | **들어오는 문은 서버1만, 나가는 길은 서버1과 서버3** | 업무 도우미(Gemini)와 소명 OCR(Google Vision)을 서버3에서 부르게 되면서 나가는 길을 열었습니다. 서버3 보안 그룹은 들어오는 연결을 하나도 받지 않습니다 |
| 원장 기록 방식 | 고치기, 더하기만 | **더하기만 (INSERT, SELECT)** | 동결과 해제, 회원 정보 변경도 새 줄로 남깁니다. 계좌의 지금 상태는 가장 최근 기록으로 봅니다 |
| 신분증과 얼굴 확인 | 서버 안 모델, 바깥 API | **Google Vision + AWS Rekognition** | 서버1에서 부릅니다. 주민등록번호 뒷자리는 가리고 사본은 S3에 저장합니다 |
| 직원 확인 | OTP, PC 인증서 | **둘 다** | 등록된 PC의 인증서를 Nginx가 확인하고, 사번과 비밀번호 뒤에 문자 인증번호를 한 번 더 묻습니다 |
| 이상거래 판정 | 규칙, 모델 | **LightGBM 모델(V2)** | 고객 로그 규칙 검사는 근거를 기록만 하고 판정을 바꾸지 않습니다 |
| 소명 대조 LLM | 바깥 API, 서버 안 모델 | **서버3 안의 Ollama** | 배포에서는 `qwen3:4b-instruct`를 씁니다. 주소와 모델은 환경변수로 바꿉니다 |
| 앞단 | ALB, Nginx | **Nginx + Let's Encrypt, 회원 앱은 CloudFront** | Nginx가 직원 PC 인증서를 직접 확인합니다. CloudFront는 고객 API만 넘깁니다 |
| DB | MySQL, PostgreSQL | **PostgreSQL 17** | 팀 결정, 로컬도 AWS RDS가 지원하는 버전에 맞췄습니다 |

> [!NOTE]
> 배포 템플릿에서 DB2의 보안 그룹은 서버2와 함께 서버1도 허용합니다. 처음 한 번 서버1이 DB 묶음을 RDS로 되살리기 때문입니다.

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 💸 이체는 이렇게 원장에 남습니다

```mermaid
sequenceDiagram
    autonumber
    participant A as 회원 앱
    participant S1 as 서버1 관문
    participant S3 as 서버3 AI
    participant S2 as 서버2 원장
    participant D as DB2 원장
    A->>S1: POST /api/customer/transfers (JWT)
    S1->>S1: 요청 번호(requestNo)로 DB1에 접수 기록
    S1->>S3: 이상거래 검사 (Redis 작업 큐)
    S3-->>S1: 정상, 저위험, 고위험
    alt 이상거래로 판정
        S1->>S1: 사건 만들기, 회원에게 알림
        S1-->>A: 이체 보류
    else 정상
        S1->>S2: POST /internal/ledger/transfers (mTLS)
        S2->>D: SERIALIZABLE 트랜잭션
        S2->>D: 계좌 비밀번호, 동결 여부, 잔액 확인
        S2->>D: 출금 줄과 입금 줄을 새로 추가
        S2-->>S1: 결과 (같은 requestNo로 다시 와도 같은 결과)
        S1->>S1: DB1 사본에 반영
        S1-->>A: 이체 결과
    end
```

| 지키는 것 | 방법 |
|---|---|
| 두 번 이체되지 않게 | 요청 번호(`requestNo`)로 같은 요청은 같은 결과를 돌려줌 |
| 응답이 끊겨도 결과를 알 수 있게 | "거절"로 적지 않고 "확인 중"으로 두었다가 같은 요청 번호로 원장 결과를 다시 확인 |
| 동시에 같은 계좌를 건드려도 맞게 | `SERIALIZABLE` 격리 수준 |
| 기록을 고칠 수 없게 | 원장은 `UPDATE`, `DELETE` 없이 **새 줄을 더하기만** 함 |
| 동결된 계좌에서 돈이 나가지 않게 | 해제되지 않은 동결이 있으면 출금과 이체를 막음 |
| 아무 서버나 원장을 부르지 못하게 | mTLS로 인증서 CN이 `external-server`인 요청만 받음 |

입금과 출금은 이상거래 검사 없이 Redis 큐로 서버2에 보냅니다. 입금은 실제 은행 연동이 아닌 교육용입니다.

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🚨 이상거래 대응 흐름

```mermaid
stateDiagram-v2
    direction LR
    [*] --> 탐지: 서버3 V2 모델, 이체 보류
    탐지 --> 소명요청: 고위험은 바로, 저위험은 직원이 요청
    탐지 --> 오탐종결: 저위험을 직원이 확인
    소명요청 --> 소명도착: 회원이 앱으로 제출
    소명요청 --> 동결: 72시간 안에 내지 않음
    동결 --> 소명요청: 직원이 다시 요청
    소명도착 --> 소명요청: 증빙이 부족해 다시 요청
    소명도착 --> 상신: 직원이 서류 대조, 보고서 작성
    상신 --> 해제: 팀장이 해제 승인
    상신 --> 유지: 팀장이 유지 승인 또는 반려
    유지 --> 소명요청: 직원이 다시 요청
    유지 --> 상신: 반려된 보고서를 고쳐 다시 올림
    오탐종결 --> [*]
    해제 --> [*]
```

1. **탐지**: 이체를 접수하면 서버3의 V2 모델(LightGBM)이 정상, 저위험, 고위험으로 나눕니다. 이상이면 원장에 보내지 않고 사건을 만듭니다.
2. **소명**: 고위험은 72시간 기한으로 바로 소명을 요청합니다. 회원은 앱에서 거래 경위와 사진이나 PDF를 냅니다.
3. **AI 대조**: 서버3이 서류 글자를 읽고(Google Vision) 소명, 서류, 거래를 LLM으로 견줘 항목마다 일치, 불일치, 확인불가를 원문 인용과 함께 보여 줍니다. 판단은 직원이 합니다.
4. **결재**: 사원이 보고서에 서명해 올리면 팀장이 승인하거나 이유를 적어 반려합니다.
5. **원장 반영**: 기한이 지나면 출금 계좌를 자동으로 동결하고, 동결된 계좌의 해제가 승인되면 원장에 해제 줄을 더합니다. 동결 전에 해제가 승인되면 거래 보류만 풉니다.

- **만든 사람과 승인한 사람은 달라야 합니다.** 동결과 해제 기록에 `registered_by <> approved_by` 제약을 DB에 걸었습니다 (maker-checker). 자동 동결은 시스템 번호 두 개로 남깁니다.
- **해제도 기록을 고치지 않습니다.** 해제는 새 줄로 남기고, 어떤 동결을 푸는지 `releases_id`로 가리킵니다.
- **고객 로그 검사**를 켜면 V2가 이상으로 판정한 이체만 고객의 과거 거래와 비교해 근거를 따로 기록합니다. 기본은 꺼짐이고 등급과 거래 판정을 바꾸지 않습니다. 자세한 내용은 [FDS 실행 가이드](docs/fds-shadow-guide.md)에 있습니다.

> [!IMPORTANT]
> 두 기능은 기본으로 꺼져 있습니다.
> - 판정을 이체에 반영하기: `fink.fds.demo-policy.enabled=true`. 끄면 이체가 "검사 중"에서 넘어가지 않습니다. 배포 설정에서는 켜져 있습니다.
> - 원장 동결과 해제 자동 반영: `fink.ledger.restrictions.start-at`에 시작 시각을 적습니다. 비워 두면 기한이 지나거나 해제가 승인돼도 원장은 바뀌지 않습니다. 저장소의 배포 설정에는 아직 이 값이 없습니다.

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🤖 직원 업무 AI 도우미

직원 웹 어느 화면에서나 옆 창으로 열어 법령, 은행 업무, 지금 보는 사건을 물을 수 있습니다. 답에는 찾은 조항을 붙이고, 대화는 이어집니다.

```mermaid
flowchart LR
    Q[직원 질문] --> S1[서버1<br/>내 사건인지 확인,<br/>숫자와 거래는 SQL로]
    S1 -->|Redis 작업 큐| AG[서버3 에이전트<br/>LangGraph + Gemini]
    AG --> T1[법령, 가이드북 검색<br/>pgvector]
    AG --> T2[사건 도구<br/>거래 비교, 소명 읽기,<br/>거래 찾기, 급한 사건]
    T1 --> AG
    T2 --> AG
    AG --> A[답과 근거 조항]
```

| 버튼 | 하는 일 |
|---|---|
| 자동 | Gemini가 아래 도구 7개 중 필요한 것을 골라 씀 (에이전트) |
| 법률 | 통신사기피해환급법에서 조항을 찾아 답함 (RAG) |
| 은행 업무 | 은행 업무 가이드북에서 찾아 답함 (RAG). 가이드북은 가상 은행의 예시 문서 |

| 도구 | 찾는 것 |
|---|---|
| `search_rule`, `search_guide` | 법령 조항, 은행 업무 가이드북 |
| `check_case` | 이 거래가 같은 계좌의 지난 거래와 얼마나 다른지 |
| `read_reason` | 고객이 낸 소명 글 |
| `find_sent`, `find_day` | 같은 받는 계좌로 보낸 기록, 거래 직전 24시간의 입출금 |
| `find_cases` | 내가 맡은 사건 중 급한 것 |

- **숫자는 코드가 셉니다.** 거래 비교는 서버1이 SQL로 계산하고 Gemini는 말로 설명만 합니다.
- **사건은 맡은 직원에게만** 보여 줍니다. 서버1이 먼저 확인하고 개인정보를 가린 뒤 보냅니다.
- **DB 권한을 좁혔습니다.** 서버3은 도우미 전용 계정으로만 DB1에 붙습니다.
- **고칠 때마다 채점합니다.** 점수와 틀린 질문은 [도우미 채점 기록](docs/agent-eval.md)과 [규정 검색 채점 기록](docs/rule-search-eval.md)에 남깁니다. 틀린 답이 나올 수 있어 결정은 직원이 합니다.

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 💳 마이너스통장

회원이 앱에서 마이너스통장을 신청하고 쓰며, 직원이 웹에서 심사합니다. 여신 기능은 `credit-extension`의 별도 서버와 전용 DB에서 돌고, 고객과 직원은 서버1을 거쳐서만 씁니다.

```mermaid
flowchart LR
    APP[회원 앱] --> S1[서버1<br/>로그인 확인]
    WEB[직원 웹<br/>여신 심사] --> S1
    S1 <-->|mTLS| CR[여신 서버<br/>신청, 심사, 약정, 이자]
    CR --> CDB[(여신 DB)]
    S1 ==>|자금 실행 mTLS| S2[서버2 원장]
```

| 단계 | 내용 |
|---|---|
| 신청과 심사 | 회원이 신청하면 직원이 승인하거나 거절. 거절 이유는 한국어로 나눠 안내 |
| 약정 | 약관 동의와 문자 인증 뒤 한도 열림 |
| 이용 | 인출과 상환. 계좌 비밀번호를 확인하고 원장에 기록 |
| 관리 | 이자 청구, 이자 자동 출금 약정, 기간 연장, 계약 종료, 금융 분석 |

- 기본은 꺼져 있고 `credit.identity.enabled`, `credit.funding.enabled`, `fink.ledger.credit.enabled`로 켭니다.
- 실행과 설계 문서는 [credit-extension](credit-extension/README.md)에 있습니다.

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
| 서버2가 처리하다 꺼지면 Redis 리스트에서 꺼낸 요청이 사라짐 | 리스트를 스트림으로 바꾸고, 30초 넘게 끝나지 않은 요청은 다른 일꾼이 이어받음 | 처리 중에 꺼져도 요청이 남음 |
| 도우미가 "왜 고위험이야?"에 이유를 지어냄 | 소명을 읽는 도구를 더하고 지침을 고친 뒤 화면에 고정 안내를 넣음 | 근거가 없으면 모른다고 답하게 함, 남은 오답은 채점 기록에 적음 |
| 로컬 PostgreSQL 19는 AWS RDS가 아직 지원하지 않음 | 팀 모두 17.12로 맞춤 | 배포할 때 버전 차이 없음 |

> [!WARNING]
> 아직 남은 문제: 한 주제가 두 이슈로 나뉘는 경우가 있고, AI 요약에서 회사 이름에 가끔 오타가 납니다.

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🗄 데이터베이스

PostgreSQL을 씁니다. 저장소의 SQL 기준으로 표 51개이고, DB 번호는 서버 번호와 같습니다.

| DB | 쓰는 서버 | 표 | 담는 것 |
|---|---|---:|---|
| DB1 서비스 | 서버1 (서버3은 업무 도우미 표만) | 23 | 로그인과 기기, 신분증, 이체 접수, 사건, 소명, 보고서, 결재, 알림, 직원과 PC, 감사 로그, 도우미 문서 조각, DB2 사본 |
| DB2 원장 | 서버2 | 14 | 핵심 5개(회원, 회원 정보 이력, 계좌, 거래, 동결과 해제), 이체 요청과 교육용 입금 승인 2개, 여신 자금 7개 |
| 시황 DB | 서버1 | 14 | 채널, 원문, 이슈, 시장 값, 예측, 채점, AI 피드백 평가와 출처, 검사 기록 |

- 시황 DB는 DB1과 같은 PostgreSQL 안의 `market` 스키마입니다.
- 여신 전용 DB는 따로 있고 `credit-extension/database/migrations`가 만듭니다.
- **DB2에서 DB1로 사본 맞추기**: 매일 00시에 계좌와 거래를 비교해 빠진 것을 채우고 다른 것을 셉니다. 기본은 꺼짐입니다(`fink.ledger.copy-sync.enabled`).

**DB2 원장의 핵심 표 5개**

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
| 서버3 | ![Python](https://img.shields.io/badge/Python_3.12-3776AB?style=flat-square&logo=python&logoColor=white) ![FastAPI](https://img.shields.io/badge/FastAPI-009688?style=flat-square&logo=fastapi&logoColor=white) ![LightGBM](https://img.shields.io/badge/LightGBM-2E7D32?style=flat-square) ![scikit-learn](https://img.shields.io/badge/scikit--learn_HDBSCAN-F7931E?style=flat-square&logo=scikitlearn&logoColor=white) ![ONNX Runtime](https://img.shields.io/badge/ONNX_Runtime-005CED?style=flat-square&logo=onnx&logoColor=white) ![LangGraph](https://img.shields.io/badge/LangGraph-1C3C3C?style=flat-square&logo=langchain&logoColor=white) ![Gemini](https://img.shields.io/badge/Gemini-8E75B2?style=flat-square&logo=googlegemini&logoColor=white) ![Ollama](https://img.shields.io/badge/Ollama-000000?style=flat-square&logo=ollama&logoColor=white) |
| 데이터 | ![PostgreSQL](https://img.shields.io/badge/PostgreSQL_17-4169E1?style=flat-square&logo=postgresql&logoColor=white) ![pgvector](https://img.shields.io/badge/pgvector-4169E1?style=flat-square) ![Redis](https://img.shields.io/badge/Redis_Streams-DC382D?style=flat-square&logo=redis&logoColor=white) |
| 앱과 웹 | ![Flutter](https://img.shields.io/badge/Flutter-02569B?style=flat-square&logo=flutter&logoColor=white) ![React](https://img.shields.io/badge/React_19-61DAFB?style=flat-square&logo=react&logoColor=black) ![Vite](https://img.shields.io/badge/Vite-646CFF?style=flat-square&logo=vite&logoColor=white) |
| 인프라 | ![AWS](https://img.shields.io/badge/AWS_VPC_EC2_RDS_S3-FF9900?style=flat-square) ![AWS](https://img.shields.io/badge/ElastiCache_EFS_CloudFront-FF9900?style=flat-square) ![CloudFormation](https://img.shields.io/badge/CloudFormation-FF9900?style=flat-square) ![Nginx](https://img.shields.io/badge/Nginx-009639?style=flat-square&logo=nginx&logoColor=white) ![Grafana](https://img.shields.io/badge/Grafana_Loki_Alloy-F46800?style=flat-square&logo=grafana&logoColor=white) |
| 외부 연동 | ![Google Vision](https://img.shields.io/badge/Google_Vision-4B5563?style=flat-square) ![Rekognition](https://img.shields.io/badge/AWS_Rekognition-4B5563?style=flat-square) ![Solapi](https://img.shields.io/badge/Solapi_문자-4B5563?style=flat-square) ![ECOS](https://img.shields.io/badge/한국은행_ECOS-4B5563?style=flat-square) ![KRX](https://img.shields.io/badge/KRX_Open_API-4B5563?style=flat-square) |
| 설계와 협업 | ![Figma](https://img.shields.io/badge/Figma-F24E1E?style=flat-square&logo=figma&logoColor=white) ![GitHub](https://img.shields.io/badge/GitHub-181717?style=flat-square&logo=github&logoColor=white) |

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🚧 진행 상황

```mermaid
timeline
    title Fink! 진행 기록 (2026)
    11-25 : 아키텍처 설계 시작
    11-28 : 고객 로그인
    12-01 : 문자 인증과 감사 로그 : PostgreSQL 결정
    12-03 : 서버1과 서버2 mTLS : 임베딩 모델 비교
    12-05 : 회원 앱과 직원 웹 코드
    12-09 : 가입부터 계좌 개설까지 실제 API 연결
    12-13 : 서버1과 서버2를 Redis 스트림 큐로
    12-16 : V2 모델 연결 : 소명 대조 LLM : 직원 PC 등록
    12-17 : 소명 결재
    12-21 : 직원 업무 도우미
    12-24 : 기한이 지나면 동결 : 도우미 대화 이어 하기
    12-26 : AWS 배포 템플릿과 설치 스크립트
    12-27 : 마이너스통장 연동
    12-28 : 체험 로그인
    12-29 : AWS 배포 종료
```

<details open>
<summary><b>기능별 상태</b></summary>
<br />

**코드가 main에 있는 것**
- [x] 회원 로그인(기기 + 간편 비밀번호, 5번 틀리면 잠금), 가입, 새 기기 등록, 내 정보 수정
- [x] 계좌 개설: 신분증 읽기, 얼굴 비교, 신분증 사본 보관
- [x] 직원 로그인: PC 인증서, 사번과 비밀번호, 문자 인증번호. 팀장의 PC 등록과 해지
- [x] 입출금과 이체, 처리 중인 이체 이어 하기와 취소
- [x] 이상거래 판정, 사건 만들기, 이체 보류, 회원 알림
- [x] 소명 제출과 재제출, AI 대조, 보고서 상신, 팀장 승인과 반려
- [x] 직원 업무 AI 도우미
- [x] 마이너스통장 신청, 심사, 약정, 인출과 상환
- [x] 시황 수집, 이슈 Top 20, 예측과 자동 채점, AI 피드백, AI 도우미
- [x] 감사 로그, 요청 기록(`X-Request-Id`), Grafana 로그 화면 설정
- [x] AWS 배포 템플릿과 서버 설치, 업데이트 스크립트

**코드는 있지만 기본으로 꺼 둔 것**
- 원장 동결과 해제 자동 반영 (`fink.ledger.restrictions.start-at`)
- 매일 00시 DB2에서 DB1로 사본 맞추기 (`fink.ledger.copy-sync.enabled`)
- 고객 로그 검사 (`FDS_SHADOW_ENABLED`)

**남은 것**
- [ ] 직원 웹 예시 모드에만 있는 화면 정리 (계좌 동결과 해제 요청 등)
- [ ] 소명 서류 저장을 EFS에서 S3로 옮기기

</details>

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## ▶️ 실행 방법

> [!CAUTION]
> 비밀값(DB 비밀번호, JWT 키, 문자와 외부 API 키)은 저장소에 올리지 않습니다. `application.properties`와 `.env`는 예시 파일을 복사해 각자 채웁니다.

**준비물**: JDK 17, PostgreSQL 17, Redis, Python 3.12, OpenSSL (앱과 웹은 Node 22.13 이상, Flutter 3.47 이상). 업무 도우미를 쓰려면 PostgreSQL에 pgvector도 설치합니다.

### 1. DB 만들기

서버1과 서버2는 서로 다른 DB를 씁니다. 두 파일은 표와 샘플 데이터를 넣습니다. **새 DB에서만 실행합니다.**

```bash
psql -d db1 -f external-server/src/main/resources/db/init2.sql    # DB1 서비스 + 시황 (약 85MB)
psql -d db2 -f internal-server/src/main/resources/db/init.sql     # DB2 원장
```

이체, 업무 도우미, 여신에 필요한 표는 같은 `db` 폴더의 나머지 SQL에 있습니다.

| 기능 | DB1 | DB2 |
|---|---|---|
| 이체 | `transfer-write.sql`, `transfer-intent-fds-held.sql` | `ledger-transfer-write.sql` |
| 업무 도우미 | `rule_chunk.sql` (전용 계정은 `deploy/rule-account.sql`) | |
| 여신 자금 | | `credit-funding.sql`, `credit-funding-*.sql` |

### 2. 서버 설정

```bash
cp external-server/src/main/resources/application.properties.example external-server/src/main/resources/application.properties
cp internal-server/src/main/resources/application.properties.example internal-server/src/main/resources/application.properties
cp ai-server/.env.example ai-server/.env
```

<details>
<summary><b>채워야 하는 값 펼쳐 보기</b></summary>
<br />

| 어디 | 값 |
|---|---|
| 서버1 기본 | `spring.datasource.*`, `spring.data.redis.*`, `jwt.secret`, `sms.api-key`, `sms.api-secret`, `sms.from` |
| 서버1 계좌 개설 | `google.vision.api-key`, `idcard.bucket`과 AWS 키. AWS 키가 없는 개발 PC는 `face.check-on=false`, `idcard.copy-on=false` |
| 서버1 직원 PC | `pc.ca.key-file`, `pc.ca.cert-file`. PC 인증서가 없는 개발 PC는 `pc.check-on=false` |
| 서버1 시황 | `market.ecos.api-key`, `market.krx.api-key`, `market.telegram.enabled`, `market.gemini.api-key` |
| 서버1과 서버3 | 같은 Redis 주소. 서버1은 `ai.jobs.redis.url`(환경변수 `AI_JOBS_REDIS_URL`), 서버3은 `.env`의 `AI_JOBS_REDIS_URL` |
| 서버2 기본 | `spring.datasource.*`(서버1과 다른 DB), `spring.data.redis.*`(서버1과 같은 Redis) |
| 서버3 업무 도우미 | `GEMINI_API_KEY`, `RULE_DB_HOST`, `RULE_DB_PORT`, `RULE_DB_NAME`, `RULE_DB_USER`, `RULE_DB_PASSWORD` |
| 서버3 소명 대조 | `GOOGLE_VISION_API_KEY`, `EXPLANATION_STORAGE_DIR`, `EXPLANATION_LLM_URL`, `EXPLANATION_LLM_MODEL` ([소명 대조 안내](ai-server/explanation/README.md)) |
| 고객 로그 검사 (선택) | 서버1과 서버3 모두 `FDS_SHADOW_ENABLED=true` |

**이체를 켤 때** (기본은 꺼짐)

| 어디 | 값 |
|---|---|
| 서버1 | `fink.transfer.write.enabled`, `fink.transfer.write.prerequisites-verified`, `fink.ledger.transfer-mtls.enabled`, `internal.url`, `spring.ssl.bundle.pem.internal.*`, `fink.fds.demo-policy.enabled` |
| 서버2 | `fink.ledger.store.enabled`, `fink.ledger.write.enabled`, `fink.ledger.account-auth.enabled`, `fink.ledger.transfer-mtls.enabled`, `server.ssl.bundle`, `server.ssl.client-auth=need` |
| 두 서버 | `fink.ledger.payload-key` (같은 Base64 32바이트 키). 원장 Redis는 TLS가 필요함 |

켠 상태의 전체 예는 `deploy/aws/server1/server1.properties`와 `deploy/aws/server2/server2.properties`에 있습니다.

</details>

서버 사이 mTLS와 직원 PC 인증서는 기능을 켤 때만 만듭니다.

```powershell
powershell -ExecutionPolicy Bypass -File scripts\make-dev-certs.ps1    # 서버1과 서버2, 기본 위치 C:\fink-certs
powershell -ExecutionPolicy Bypass -File scripts\make-pc-cert.ps1      # 직원 PC, TPM 2.0 필요
```

### 3. 서버 켜기

Redis를 먼저 켜고, 서버마다 터미널을 따로 엽니다.

```bash
cd internal-server && ./gradlew bootRun    # 서버2, 8081
cd external-server && ./gradlew bootRun    # 서버1, http://localhost:8080
```

```powershell
# 서버3 http://127.0.0.1:8000
cd ai-server
py -3.12 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe start.py
```

`start.py`는 이상거래, 소명, 시황을 맡는 `job_worker.py`도 함께 켭니다. **업무 도우미 일꾼은 따로 켭니다.**

```powershell
cd ai-server
.\.venv\Scripts\python.exe -c "from rule.save import save_doc; print(save_doc('refund_law.txt'), save_doc('guide_book.txt'))"    # 처음 한 번, 문서 저장
.\.venv\Scripts\python.exe -m rule.rule_worker
```

임베딩 모델 파일은 커서 저장소에 없습니다. 업무 도우미는 `ai-server/rule/model/`에 `model.onnx`와 `tokenizer.json`을, 시황은 `ai-server/market/model/`에 [시황 안내](ai-server/market/README.md)의 파일을 넣습니다.

### 4. 화면 켜기

```powershell
# 직원 웹과 시황 터미널 http://localhost:5173
cd front/staff-web
npm install
npm run dev
```

직원 웹은 처음에 예시 데이터로 뜹니다. 서버에 연결하려면 `front/staff-web/.env.local`에 아래 두 줄을 적고 다시 켭니다.

```properties
VITE_SERVER_LOGIN=true
VITE_SERVER_MARKET=true
```

```powershell
# 회원 앱 http://localhost:4000
cd front/member-app
flutter pub get
flutter run -d chrome
```

회원 앱은 서버1에 연결합니다. `--dart-define=IS_EXAMPLE=true`를 붙이면 홈과 거래 화면이 예시 데이터로 바뀌지만, 가입과 로그인에는 서버1이 필요합니다. 휴대폰에서 켜는 법은 [회원 앱 안내](front/member-app/README.md)에 있습니다.

### 5. 시험과 배포

```bash
cd external-server && ./gradlew test
cd internal-server && ./gradlew test
```

AWS 배포 순서는 [AWS 배포 안내](deploy/aws/README.md)에 있습니다. 배포는 2026-12-29에 종료해 지금 켜져 있는 서버는 없습니다.

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 📁 폴더 구조

```
regular-project-2/
├─ external-server/      서버1 관문 (Spring Boot)
│  ├─ src/main/java/external/
│  │  ├─ auth/  otp/  sms/  security/     회원과 직원 로그인, 문자 인증, JWT
│  │  ├─ member/  account/  idcard/       내 정보, 계좌 개설, 신분증과 얼굴 확인
│  │  ├─ queue/                           서버2로 보내는 Redis 스트림 큐
│  │  ├─ transfer/                        입출금과 이체, 이상거래 검사, 원장 사본
│  │  ├─ incident/  notification/         사건, 소명, 결재, 동결 연동, 회원 알림
│  │  ├─ staff/  employee/  workstation/  직원 조회 화면, 직원, 등록 PC
│  │  ├─ rule/  ai/                       업무 도우미, 서버3 작업 큐
│  │  ├─ credit/                          마이너스통장 연동
│  │  ├─ market/                          시황 수집, 예측과 채점, 서버3 시황 연결
│  │  └─ common/  config/                 감사 로그, 요청 기록, 오류 코드, 바깥 API 설정
│  └─ src/main/resources/db/              DB1 표와 샘플 데이터
├─ internal-server/      서버2 원장 (Spring Boot)
│  ├─ src/main/java/internal/{queue,member,account,ledger,security,common}
│  ├─ src/main/resources/db/              DB2 표와 샘플 데이터
│  └─ LEDGER-API.md                       원장 API 설계 기록
├─ ai-server/            서버3 AI (FastAPI + Redis 일꾼)
│  ├─ fds/  models/                       이상거래 판정과 V2 모델
│  ├─ fds_model/                          모델 학습
│  ├─ customer_log_engine/  hybrid_fds/   고객 로그 검사와 연구 기록
│  ├─ explanation/                        소명 서류 OCR과 대조
│  ├─ rule/                               직원 업무 도우미
│  └─ market/                             시황 분석
├─ credit-extension/     마이너스통장 (여신 API, 분석, 전용 DB)
├─ front/                member-app (Flutter), staff-web (React), screenshots
├─ deploy/               AWS 템플릿, Nginx, Grafana와 Loki, 배포 설정
├─ docs/                 큐 설명, FDS 가이드, 도우미 채점 기록
├─ infra/                AWS 망 초기 설계 문서
├─ research/             이상거래 모델 연구 기록
└─ scripts/              개발용 인증서 만드는 스크립트
```

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🤝 협업 규칙

| 항목 | 규칙 |
|---|---|
| 브랜치 | 사람마다 자기 브랜치, 정리되면 `main`으로 합침 |
| 커밋 | `feat(대상): 내용`, `fix`, `refactor`, `docs`, `chore` 머리말과 고친 클래스나 파일 이름 |
| 작업 번호 | 인프라 `INFRA-00 ~ 07`, 원장 API `API-01 ~ 08`, 화면 회원 M, 직원 S, 시황 T |
| 비밀값 | 각 서버의 설정 파일과 환경변수에만, 저장소에는 예시 파일만 |

```mermaid
pie showData
    title main 커밋 종류 (합치기 커밋 제외, 12월 28일 기준 923개)
    "feat" : 542
    "docs" : 122
    "fix" : 67
    "chore" : 59
    "refactor" : 49
    "test" : 23
    "그 밖" : 61
```

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 👥 팀

| 이름 | 맡은 일 |
|---|---|
| [박현민](https://github.com/hyeon9654) | 저장소 관리, AWS 망 설계, 서버1 이체와 서버2 원장, 마이너스통장(여신) |
| [seokam36](https://github.com/seokam36) | 회원 가입과 로그인, 계좌 개설(신분증, 얼굴), 직원 로그인과 PC 인증서 등록, 감사 로그, 서버1과 서버2 사이 mTLS와 Redis 스트림 큐, 직원 업무 AI 도우미 |
| [안병준](https://github.com/abjsky1) | 아키텍처와 DB 설계, 시황 분석(수집, 이슈 묶기, 채점, AI 피드백), Figma 화면 설계, 회원 앱과 직원 웹 화면, AWS 배포 템플릿 |
| hsyonii | 원장 DB 표와 샘플 데이터, 소명 제출과 AI 대조, 결재 |
| yoohyuniverse | 이상거래 탐지 모델(V2)과 서버1 연결, 고객 로그 검사와 연구 |

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>
