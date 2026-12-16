// 화면 예시 값 ( 구글 시트 "4.DB1 서비스" 예시와 같은 값 )
// 서버1 API 가 정해지면 api/client.js 의 EXAMPLE 을 false 로 바꾸고 이 파일은 쓰지 않는다

// 직원 ( 예시 로그인 : 20190412 사원 , 20120301 팀장 )
export const employees = [
    { employeeNo : "20190412" , name : "김하늘" , role : "사원" , team : "이상거래대응팀" , phone : "010-****-4412" } ,
    { employeeNo : "20120301" , name : "박지훈" , role : "팀장" , team : "이상거래대응팀" , phone : "010-****-0301" }
];

// 결재할 수 있는 팀장
export const leaders = [ "박지훈 팀장" , "오세훈 팀장" ];

// 이 PC ( 서버1 이 기기 키로 확인한 등록 PC )
export const pc = "BANK-PC-001";

// S3 내 업무
export const dashboard = {
    now : "2026.11.26 (목) 14:30 기준" ,
    counts : [
        { name : "이상거래 알림" , value : "6건" , note : "오늘 탐지" , to : "/alerts" } ,
        { name : "소명서류 도착" , value : "1건" , note : "회원 앱 제출" , to : "/evidence/CA-20261126-0007" } ,
        { name : "작성 중 보고서" , value : "0건" , note : "내가 작성하는 보고서" , to : "/reports/RP-20261126-0014" } ,
        { name : "결재 진행 중" , value : "0건" , note : "팀장 확인 대기" , to : "/reports/RP-20261126-0014" }
    ] ,
    cases : [
        { caseNo : "CA-20261124-0003" , member : "윤**" , stage : "승인" , deadline : "12.01 · D-5" , next : "결과 확인" , to : "/alerts/CA-20261124-0003" } ,
        { caseNo : "CA-20261126-0007" , member : "홍길동" , stage : "소명도착" , deadline : "12.03 · D-7" , next : "소명서류 확인" , to : "/evidence/CA-20261126-0007" } ,
        { caseNo : "CA-20261126-0005" , member : "이**" , stage : "소명요청" , deadline : "12.03 · D-7" , next : "상세 보기" , to : "/alerts/CA-20261126-0005" } ,
        { caseNo : "CA-20261126-0008" , member : "김**" , stage : "동결" , deadline : "12.03 · D-7" , next : "소명 요청" , to : "/alerts/CA-20261126-0008" }
    ] ,
    jobs : [
        { name : "이상거래 탐지" , note : "12:00 완료 · 신규 5건" , state : "완료" } ,
        { name : "소명서류 문자 인식" , note : "14:21 홍길동 서류 2개" , state : "완료" } ,
        { name : "일일 거래 집계" , note : "09:00 완료" , state : "완료" }
    ]
};

// S4 이상거래 탐지 알림 ( evidence : 소명서류 상태 , files : 파일 수 )
export const alerts = {
    now : "2026.11.26 (목) 14:30 기준" ,
    rows : [
        { time : "11.26 12:00" , caseNo : "CA-20261126-0005" , member : "이**" , accountNo : "110-552-908113" , rule : "단시간 다수 입금 후 출금 시도" , risk : 92 , stage : "소명요청" , assignee : "김하늘" , evidence : "미제출" } ,
        { time : "11.26 12:00" , caseNo : "CA-20261126-0006" , member : "박**" , accountNo : "110-998-120455" , rule : "새 기기 로그인 직후 고액 이체" , risk : 88 , stage : "동결" , assignee : "이준호" , evidence : "미제출" } ,
        { time : "11.26 12:00" , caseNo : "CA-20261126-0008" , member : "김**" , accountNo : "110-310-774521" , rule : "휴면 계좌 거래 재개" , risk : 74 , stage : "동결" , assignee : "김하늘" , evidence : "미제출" } ,
        { time : "11.26 12:00" , caseNo : "CA-20261126-0009" , member : "최**" , accountNo : "110-427-306918" , rule : "해외 IP 접속 후 비밀번호 변경" , risk : 63 , stage : "확인 전" , assignee : "이준호" , evidence : "요청 전" } ,
        { time : "11.26 12:00" , caseNo : "CA-20261126-0010" , member : "정**" , accountNo : "110-683-552014" , rule : "같은 금액 소액 입금 반복" , risk : 55 , stage : "오탐종결" , assignee : "이준호" , evidence : "대상 아님" } ,
        { time : "11.26 10:20" , caseNo : "CA-20261126-0007" , member : "홍길동" , accountNo : "110-234-567890" , rule : "단시간 다수 입금 후 출금 시도" , risk : 81 , stage : "소명도착" , assignee : "김하늘" , evidence : "제출" , files : 2 } ,
        { time : "11.25 15:30" , caseNo : "CA-20261125-0012" , member : "강**" , accountNo : "110-715-208337" , rule : "첫 거래 상대에게서 고액 입금" , risk : 77 , stage : "상신" , assignee : "최수아" , evidence : "제출" , files : 1 } ,
        { time : "11.24 14:00" , caseNo : "CA-20261124-0003" , member : "윤**" , accountNo : "110-804-419260" , rule : "입금 직후 전액 이체" , risk : 85 , stage : "승인" , assignee : "김하늘" , evidence : "제출" , files : 1 } ,
        { time : "11.23 09:50" , caseNo : "CA-20261123-0009" , member : "임**" , accountNo : "110-926-650871" , rule : "짧은 시간 여러 기기 로그인" , risk : 70 , stage : "해제" , assignee : "이준호" , evidence : "제출" , files : 0 } ,
        { time : "11.22 16:20" , caseNo : "CA-20261122-0004" , member : "홍**" , accountNo : "110-581-003412" , rule : "저축예금 중도 해지 후 이체 시도" , risk : 60 , stage : "소명도착" , assignee : "최수아" , evidence : "제출" , files : 1 }
    ]
};

// S5 이상거래 상세 ( 예시는 한 건만 있다 )
export const alertDetail = {
    caseNo : "CA-20261126-0007" ,
    detectedAt : "2026.11.26 10:20" ,
    member : "홍길동" ,
    risk : 81 ,
    stage : "소명도착" ,
    rule : "단시간 다수 입금 후 출금 시도" ,
    assignee : "김하늘 사원" ,
    reasons : [
        "7분 사이 서로 다른 2명에게서 1,500,000원씩 입금" ,
        "마지막 입금 6분 뒤 2,980,000원을 다른 Fink! 계좌로 이체 시도"
    ] ,
    transactions : [
        { time : "11.26 10:02" , type : "입금" , other : "최**" , amount : "+1,500,000" , no : "TX-20261126-005003" , state : "완료" } ,
        { time : "11.26 10:09" , type : "입금" , other : "정**" , amount : "+1,500,000" , no : "TX-20261126-005120" , state : "완료" } ,
        { time : "11.26 10:15" , type : "이체 시도" , other : "110-427-306918" , amount : "-2,980,000" , no : "RQ-20261126-0094" , state : "거절" }
    ] ,
    account : [
        [ "회원" , "홍길동 (M-20240312-0001)" ] ,
        [ "계좌" , "입출금 통장 110-234-567890" ] ,
        [ "계좌 상태" , "동결 · 11.26 10:31" ] ,
        [ "동결번호" , "FR-20261126-0001" ] ,
        [ "소명 제출 기한" , "2026.12.03까지" ] ,
        [ "잔액" , "4,334,500원 · 사본 14:29 반영" ]
    ] ,
    frozen : true ,
    explanation : {
        rows : [ [ "접수번호" , "EX-20261126-0031" ] , [ "제출 시각" , "2026.11.26 14:20" ] , [ "파일" , "2개" ] ] ,
        files : [ "중고거래_대화내역.png" , "판매글_캡처.jpg" ]
    } ,
    steps : [
        { state : "done" , name : "탐지" , note : "10:20 · 서버3" } ,
        { state : "done" , name : "확인" , note : "10:25 · 김하늘" } ,
        { state : "done" , name : "동결" , note : "10:31 · 승인 오세훈" } ,
        { state : "done" , name : "소명요청" , note : "10:31 · 김하늘" } ,
        { state : "done" , name : "소명도착" , note : "14:20 · 회원 앱" } ,
        { state : "wait" , name : "상신" , note : "대기" } ,
        { state : "wait" , name : "승인 또는 거절" , note : "대기" }
    ]
};

// S6 소명서류 확인
export const evidence = {
    caseNo : "CA-20261126-0007" ,
    explanationNo : "EX-20261126-0031" ,
    receivedAt : "11.26 14:20" ,
    reportNo : "RP-20261126-0014" ,
    member : "홍길동" ,
    frozenAt : "11.26 10:31" ,
    copiedAt : "14:29" ,
    relation : "중고거래 상대" ,
    story : "중고거래로 카메라를 판매하고 받은 대금입니다. 같은 날 다른 판매자에게 렌즈 대금을 보내려다 제한되었습니다." ,
    files : [ "중고거래_대화내역.png" , "판매글_캡처.jpg" ] ,
    ocr : "\"카메라 150에 살게요\" · \"입금했습니다\" · 대화 상대 닉네임 camera_kim · 11.26 09:58" ,
    items : [
        { name : "입금 1" , said : "카메라 판매 대금 150만 원" , record : "11.26 10:02 · 최** · +1,500,000" , verdict : "일치" } ,
        { name : "입금 2" , said : "설명 없음 (판매 1건만 언급)" , record : "11.26 10:09 · 정** · +1,500,000" , verdict : "불일치" } ,
        { name : "이체 시도" , said : "렌즈 대금 송금" , record : "11.26 10:15 · 110-427-306918 · -2,980,000" , verdict : "확인 불가" } ,
        { name : "대화 상대" , said : "닉네임 camera_kim" , record : "입금자명 최**와 연결 근거 없음" , verdict : "확인 불가" }
    ] ,
    opinion : "같은 금액이 서로 다른 입금자에게서 7분 간격으로 들어왔으나 판매 1건만 소명함. 렌즈 구매 증빙 없음."
};

// S7 보고서 작성
export const report = {
    reportNo : "RP-20261126-0014" ,
    caseNo : "CA-20261126-0007" ,
    savedAt : "14:52" ,
    base : [
        [ "회원" , "홍길동 (M-20240312-0001)" ] ,
        [ "계좌" , "110-234-567890" ] ,
        [ "탐지" , "11.26 10:20 · 위험 81" ] ,
        [ "동결 · 11.26 10:31" , "FR-20261126-0001" ] ,
        [ "소명 접수" , "11.26 14:20 · 파일 2개" ] ,
        [ "판정" , "일치 1 · 불일치 1 · 확인 불가 2" ]
    ] ,
    summary : "11월 26일 10:02와 10:09에 서로 다른 입금자 2명에게서 각 1,500,000원이 입금되었고, 10:15에 2,980,000원을 다른 Fink! 계좌로 이체하려다 거절됨. 10:31 계좌 동결 후 소명을 요청함." ,
    opinion : "동일 금액이 서로 다른 입금자에게서 7분 간격으로 들어왔으나 회원은 판매 1건만 소명함. 이체 시도 건의 렌즈 구매 증빙도 제출되지 않아 중고거래 사기 피해금 경유 가능성을 배제할 수 없음. 동결 유지 후 추가 서류를 요청하는 것이 타당함." ,
    attached : [ "회원 소명서류 2개" , "항목별 판정표" , "관련 거래 내역 (DB1 사본)" , "동결 기록 FR-20261126-0001" ]
};

// S8 상신된 서류 알림
export const submits = {
    now : "2026.11.26 (목) 15:00 기준" ,
    rows : [
        { time : "11.26 14:55" , reportNo : "RP-20261126-0014" , version : "v2" , member : "홍길동" , caseNo : "CA-20261126-0007" , writer : "김하늘" , action : "동결 유지" , evidence : "제출" , files : 2 , approver : "박지훈" , state : "결재 대기" } ,
        { time : "11.26 13:40" , reportNo : "RP-20261126-0012" , version : "v1" , member : "강**" , caseNo : "CA-20261125-0012" , writer : "최수아" , action : "동결 해제" , evidence : "제출" , files : 1 , approver : "오세훈" , state : "결재 대기" } ,
        { time : "11.26 12:35" , reportNo : "RP-20261126-0011" , version : "v1" , member : "정**" , caseNo : "CA-20261126-0010" , writer : "이준호" , action : "오탐 종결" , evidence : "대상 아님" , approver : "박지훈" , state : "승인" , decidedAt : "12:50" } ,
        { time : "11.25 14:00" , reportNo : "RP-20261125-0031" , version : "v2" , member : "윤**" , caseNo : "CA-20261124-0003" , writer : "김하늘" , action : "동결 유지 · 통보 검토" , evidence : "제출" , files : 1 , approver : "박지훈" , state : "승인" , decidedAt : "11.25 17:20" } ,
        { time : "11.25 10:10" , reportNo : "RP-20261125-0031" , version : "v1" , member : "윤**" , caseNo : "CA-20261124-0003" , writer : "김하늘" , action : "동결 유지" , evidence : "제출" , files : 1 , approver : "박지훈" , state : "거절" , decidedAt : "11.25 11:30" } ,
        { time : "11.24 11:00" , reportNo : "RP-20261124-0022" , version : "v1" , member : "임**" , caseNo : "CA-20261123-0009" , writer : "이준호" , action : "동결 해제" , evidence : "제출" , files : 0 , approver : "오세훈" , state : "승인" , decidedAt : "11.26 13:45" }
    ]
};

// S9 최종 결재
export const approval = {
    reportNo : "RP-20261126-0014" ,
    version : "v2" ,
    caseNo : "CA-20261126-0007" ,
    submittedAt : "11.26 14:55" ,
    member : "홍길동" ,
    writer : "김하늘" ,
    approver : "박지훈" ,
    action : "동결 유지" ,
    verdict : "일치 1 · 불일치 1 · 확인 불가 2" ,
    risk : "81 · 높음" ,
    summary : report.summary ,
    opinion : report.opinion ,
    attached : [ "소명서류 2개 보기" , "항목별 판정표" , "관련 거래 내역" , "동결 기록 FR-20261126-0001" ]
};

// S10 계좌 동결 · 해제 요청 ( type : 동결 요청할 사건 , 해제 요청할 사건 )
export const freeze = {
    cases : [
        {
            type : "동결" ,
            caseNo : "CA-20261126-0005" ,
            label : "CA-20261126-0005 · 서버3 탐지 · 위험 92" ,
            account : [ [ "계좌번호" , "110-552-908113" ] , [ "예금주" , "이도윤 (M-20230510-0001)" ] , [ "현재 상태" , "정상 · DB1 사본 12:20 반영" ] ] ,
            restrictionNo : "FR-20261126-0002" ,
            steps : [
                { state : "done" , name : "요청" , note : "김하늘 · 12:20" } ,
                { state : "now" , name : "팀장 승인" , note : "박지훈 · 대기" } ,
                { state : "wait" , name : "원장 등록" , note : "서버1이 서버2에 요청 · DB2" } ,
                { state : "wait" , name : "사본 반영" , note : "DB1 · 1분 안" } ,
                { state : "wait" , name : "회원 앱 알림" , note : "정지 · 소명 요청" }
            ] ,
            history : [
                { no : "FR-20250728-0001-R" , action : "해제" , at : "2025.08.02" , approver : "박지훈" } ,
                { no : "FR-20250728-0001" , action : "동결" , at : "2025.07.28" , approver : "박지훈" }
            ]
        } ,
        {
            type : "해제" ,
            caseNo : "CA-20261126-0007" ,
            label : "CA-20261126-0007 · 서버3 탐지 · 위험 81" ,
            account : [ [ "계좌번호" , "110-234-567890" ] , [ "예금주" , "홍길동 (M-20240312-0001)" ] , [ "현재 상태" , "동결 · DB1 사본 14:29 반영" ] ] ,
            restrictionNo : "FR-20261126-0001" ,
            steps : [
                { state : "now" , name : "요청" , note : "작성 중" } ,
                { state : "wait" , name : "팀장 승인" , note : "대기" } ,
                { state : "wait" , name : "원장 등록" , note : "서버1이 서버2에 요청 · DB2" } ,
                { state : "wait" , name : "사본 반영" , note : "DB1 · 1분 안" } ,
                { state : "wait" , name : "회원 앱 알림" , note : "해제" }
            ] ,
            history : [
                { no : "FR-20261126-0001" , action : "동결" , at : "2026.11.26" , approver : "오세훈" }
            ]
        }
    ]
};

// S11 거래내역 조회 ( DB1 사본 )
export const ledger = {
    copiedAt : "2026.11.27 09:00:05" ,
    from : "2026.11.26" ,
    to : "2026.11.26" ,
    rows : [
        { txNo : "TX-20261126-005512" , time : "11.26 12:31" , accountNo : "110-234-567890" , type : "입금" , amount : "+100,000" , balance : "4,334,500" , other : "-" , memo : "-" } ,
        { txNo : "TX-20261126-005470" , time : "11.26 11:57" , accountNo : "110-683-552014" , type : "입금" , amount : "+9,900" , balance : "69,800" , other : "[외부] 220-***-******" , memo : "유**" } ,
        { txNo : "TX-20261126-005466" , time : "11.26 11:56" , accountNo : "110-683-552014" , type : "입금" , amount : "+9,900" , balance : "59,900" , other : "[외부] 220-***-******" , memo : "유**" } ,
        { txNo : "TX-20261126-005456" , time : "11.26 11:55" , accountNo : "110-926-650871" , type : "이체입금" , amount : "+1,200,000" , balance : "6,500,000" , other : "110-427-306918" , memo : "최**" } ,
        { txNo : "TX-20261126-005455" , time : "11.26 11:55" , accountNo : "110-427-306918" , type : "이체출금" , amount : "-1,200,000" , balance : "350,000" , other : "110-926-650871" , memo : "임**" } ,
        { txNo : "TX-20261126-005410" , time : "11.26 11:52" , accountNo : "110-310-774521" , type : "출금" , amount : "-3,000,000" , balance : "120,000" , other : "-" , memo : "ATM 출금" } ,
        { txNo : "TX-20261126-005403" , time : "11.26 11:48" , accountNo : "110-715-208337" , type : "이체입금" , amount : "+4,800,000" , balance : "7,150,000" , other : "110-998-120455" , memo : "박**" } ,
        { txNo : "TX-20261126-005402" , time : "11.26 11:48" , accountNo : "110-998-120455" , type : "이체출금" , amount : "-4,800,000" , balance : "200,000" , other : "110-715-208337" , memo : "강**" } ,
        { txNo : "TX-20261126-005390" , time : "11.26 11:40" , accountNo : "110-552-908113" , type : "출금" , amount : "-12,000" , balance : "7,500,000" , other : "-" , memo : "편의점 결제" } ,
        { txNo : "TX-20261126-005377" , time : "11.26 11:21" , accountNo : "110-552-908113" , type : "입금" , amount : "+7,500,000" , balance : "7,512,000" , other : "[외부] 220-***-******" , memo : "윤**" }
    ] ,
    recon : { date : "11.26" , total : "10개" , same : "9개" , diff : "1개" , note : "110-683-552014 사본 1건 누락 · 다시 복사 · 11.27 00:12" }
};

// S12 등록 PC · 접속 기록 · 감사 로그
export const security = {
    pcs : [
        { name : "BANK-PC-001" , state : "등록" , changedAt : "2026-09-01T09:00:00" } ,
        { name : "BANK-PC-002" , state : "등록" , changedAt : "2026-09-01T09:10:00" } ,
        { name : "BANK-PC-003" , state : "등록" , changedAt : "2026-09-01T09:20:00" } ,
        { name : "BANK-PC-004" , state : "등록" , changedAt : "2026-09-01T09:30:00" } ,
        { name : "BANK-PC-005" , state : "등록" , changedAt : "2026-09-01T09:40:00" } ,
        { name : "BANK-PC-006" , state : "등록" , changedAt : "2026-09-02T10:00:00" } ,
        { name : "BANK-PC-007" , state : "등록" , changedAt : "2026-09-02T10:10:00" } ,
        { name : "BANK-PC-008" , state : "등록" , changedAt : "2026-09-02T10:20:00" } ,
        { name : "BANK-PC-009" , state : "해지" , changedAt : "2026-11-20T18:00:00" } ,
        { name : "BANK-PC-010" , state : "등록" , changedAt : "2026-11-21T09:00:00" }
    ] ,
    accessDate : "11.26" ,
    access : [
        { time : "11.26 17:30" , who : "김하늘" , pc : "BANK-PC-001" , type : "종료" } ,
        { time : "11.26 17:20" , who : "박지훈" , pc : "BANK-PC-002" , type : "종료" } ,
        { time : "11.26 12:45" , who : "박지훈" , pc : "BANK-PC-002" , type : "접속" } ,
        { time : "11.26 12:20" , who : "김하늘" , pc : "BANK-PC-001" , type : "접속" } ,
        { time : "11.26 12:10" , who : "이준호" , pc : "BANK-PC-003" , type : "접속" } ,
        { time : "11.26 11:05" , who : "이준호" , pc : "미등록 PC" , type : "실패" } ,
        { time : "11.26 10:52" , who : "김하늘" , pc : "BANK-PC-001" , type : "시간초과" } ,
        { time : "11.26 10:18" , who : "김하늘" , pc : "BANK-PC-001" , type : "접속" }
    ] ,
    audits : [
        { time : "11.26 16:10" , who : "박지훈" , action : "결재" , target : "RP-20261126-0014" , error : "" } ,
        { time : "11.26 14:20" , who : "회원" , action : "소명 제출" , target : "EX-20261126-0031" , error : "" } ,
        { time : "11.26 13:00" , who : "회원" , action : "로그인" , target : "-" , error : "ACCOUNT_LOCKED" } ,
        { time : "11.26 11:05" , who : "이준호" , action : "로그인" , target : "-" , error : "DEVICE_NOT_REGISTERED" } ,
        { time : "11.26 10:31" , who : "김하늘" , action : "동결 요청" , target : "110-234-567890" , error : "" } ,
        { time : "11.26 10:24" , who : "김하늘" , action : "회원 실명 조회" , target : "M-20240312-0001" , error : "" } ,
        { time : "11.26 09:02" , who : "정민재" , action : "로그인" , target : "BANK-PC-009" , error : "DEVICE_REVOKED" } ,
        { time : "11.25 16:05" , who : "최수아" , action : "원장 조회" , target : "110-804-419260" , error : "FORBIDDEN" }
    ]
};
