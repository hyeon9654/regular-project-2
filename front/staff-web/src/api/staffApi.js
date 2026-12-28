// 직원 업무 화면이 서버1 에 부탁하는 일 모음
// 직원 API 주소는 팀이 정하기 전이라 비워 두었다. 정해지면 [경로 미정] 자리만 바꾼다
// ( 서버1 SecurityConfig 기준으로 로그인은 /api/auth/** , 업무는 /api/staff/** 아래에 온다 )
import client , { EXAMPLE , EXAMPLE_TEXT , SERVER_LOGIN } from "./client";
import * as data from "../data/staffData";

export const SERVER_EVIDENCE = SERVER_LOGIN;

export const reviewCases = async () => (await client.get("/api/staff/explanations")).data;

export const staffReviewQueue = async (leader = false) =>
    (await client.get("/api/staff/reviews", { params: { leader } })).data;

export const reviewReports = async (leader) =>
    (await client.get("/api/staff/review-reports", { params: { leader } })).data;

export const reviewReport = async (id, leader) =>
    (await client.get("/api/staff/review-reports/" + encodeURIComponent(id), { params: { leader } })).data;

export const requestCustomerEvidence = (caseNo, eventId) =>
    client.post("/api/staff/reviews/" + encodeURIComponent(caseNo) + "/request", null, { params: { eventId } });

const evidencePath = (caseNo) => "/api/staff/incidents/" + encodeURIComponent(caseNo) + "/evidence";

export const reviewFiles = async (caseNo) => (await client.get(evidencePath(caseNo))).data;

export const downloadEvidence = async (caseNo, fileId) =>
    (await client.get(evidencePath(caseNo) + "/" + fileId, { responseType: "blob" })).data;

// ---------- 1. 로그인 ----------

// 예시 직원 중에서 사번이 같은 사람 찾기 ( 없으면 서버1 과 같은 문구로 에러 )
const findExample = ( employeeNo ) => {
    const employee = data.employees.find( ( row ) => { return row.employeeNo === employeeNo; } );
    if( !employee ){ throw new Error( "사번 또는 비밀번호가 맞지 않습니다" ); }
    return employee;
}

// 1-1. 사번과 비밀번호 확인 → 문자 인증번호 보내기 ( S1 )
//   성공 : { phone : "010-****-4412" , seconds : 180 }   실패 : 에러를 던진다 ( 화면이 errorText 로 문구를 꺼낸다 )
export const login = async ( employeeNo , password ) => {
    if( !SERVER_LOGIN ){
        const employee = findExample( employeeNo );
        return { phone : employee.phone , seconds : 180 };
    }
    const response = await client.post( "/api/auth/staff/login" , { employeeNo , password } );
    return response.data;
}

// 1-2. 인증번호 확인 → 로그인 끝 ( S2 ) , 서버1 이 accessToken 쿠키( HttpOnly )를 내려 준다
//   성공 : { name : "김하늘" , role : "사원" }   실패 : 에러를 던진다
export const checkOtp = async ( employeeNo , code ) => {
    if( !SERVER_LOGIN ){
        const employee = findExample( employeeNo );
        return { name : employee.name , role : employee.role , team : employee.team };
    }
    const response = await client.post( "/api/auth/staff/otp" , { employeeNo , code } );
    return response.data;
}

// 1-2-B. 체험 계정 버튼 ( 비밀번호와 문자 인증 없이 바로 로그인 )
//   목록 : [ { employeeNo : "MASTER-001" , role : "사원" } ] , 서버1 이 체험 로그인을 꺼 두었으면 빈 목록 → 버튼이 안 보인다
export const findDemos = async ( ) => {
    if( !SERVER_LOGIN ){ return [ ]; }
    const response = await client.get( "/api/auth/staff/demo" );
    return response.data;
}
//   성공 : { name : "김하늘" , role : "사원" } ( 토큰은 쿠키로 )   실패 : 에러를 던진다
export const demoLogin = async ( employeeNo ) => {
    const response = await client.post( "/api/auth/staff/demo" , { employeeNo } );
    return response.data;
}

// 1-3. 로그인한 직원 기억하기 ( 새로고침해도 남게 브라우저 탭에 넣어 둔다 , 비밀 값은 넣지 않는다 )
export const saveUser = ( user ) => {
    sessionStorage.setItem( "user" , JSON.stringify( user ) );
}
export const loadUser = ( ) => {
    const text = sessionStorage.getItem( "user" );
    return text ? JSON.parse( text ) : null;
}
export const logout = async ( ) => {
    sessionStorage.removeItem( "user" );
    if( !SERVER_LOGIN ){ return; }
    try {
        await client.post( "/api/auth/staff/logout" );   // 서버1 이 accessToken 쿠키를 지운다 ( 204 )
    } catch {
        // 서버가 꺼져 있어도 화면은 로그아웃한다 ( 쿠키는 15분 뒤 저절로 사라진다 )
    }
}

// ---------- 1-B. 등록 PC ( 로그인을 서버1 에 연결했을 때만 진짜 , 아니면 예시 ) ----------

// 이 PC 의 이름과 상태 ( 로그인 전 , Nginx 가 확인한 PC 인증서로 서버1 이 찾는다 )
//   { name : "BANK-PC-001" , state : "등록" | "해지" | "미등록" | "인증서 없음" } , 인증서가 없으면 name 은 null
export const findPc = async ( ) => {
    if( !SERVER_LOGIN ){ return { name : data.pc , state : "등록" }; }
    const response = await client.get( "/api/auth/staff/pc" );
    return response.data;
}

// PC 목록 ( 팀장 ) : [ { name , state , changedAt } , ... ]
export const findPcs = async ( ) => {
    if( !SERVER_LOGIN ){ return data.security.pcs; }
    const response = await client.get( "/api/staff/pcs" );
    return response.data;
}

// 새 PC 등록 ( 팀장 , 201 ) : { name , password , file : pfx 파일 내용( Base64 글자 ) }
//   비밀번호는 이 답에서 한 번만 온다 ( 서버에 남지 않는다 )
export const makePc = async ( name ) => {
    const response = await client.post( "/api/staff/pcs" , { name } );
    return response.data;
}

// PC 해지 ( 팀장 , 204 )
export const stopPc = async ( name ) => {
    await client.post( "/api/staff/pcs/stop" , { name } );
}

// ---------- 2. 조회 ----------

// 화면마다 받아 올 값 이름 : 주소
const paths = {
    dashboard : "[경로 미정]" ,      // S3 내 업무
    alerts : "[경로 미정]" ,         // S4 이상거래 알림
    alertDetail : "[경로 미정]" ,    // S5 이상거래 상세
    evidence : "[경로 미정]" ,       // S6 소명서류
    report : "[경로 미정]" ,         // S7 보고서
    submits : "[경로 미정]" ,        // S8 상신 알림
    approval : "[경로 미정]" ,       // S9 결재할 보고서
    freeze : "[경로 미정]" ,         // S10 동결 요청할 사건
    ledger : "/api/staff/ledger" ,   // S11 거래내역 사본 ( 12-25 연결 )
    security : "/api/staff/security" // S12 접속 기록 · 감사 로그 ( 12-25 연결 , PC 목록은 위 findPcs )
};

// 예시 상태에서도 서버 스위치( VITE_SERVER_LOGIN )를 켜면 서버1 에서 받는 이름
export const SERVER_READS = [ "ledger" , "security" ];
export const fromServer = ( name ) => { return !EXAMPLE || ( SERVER_LOGIN && SERVER_READS.includes( name ) ); }

// name : 위 이름 , params : 조회 조건 ( 예 : { caseNo : "CA-..." } )
export const read = async ( name , params ) => {
    if( !fromServer( name ) ){ return data[name]; }
    const response = await client.get( paths[name] , { params } );
    return response.data;
}

// ---------- 3. 등록 ( 상신 , 결재 , 동결 요청 ... ) ----------

// 기록을 고치지 않고 새로 더하는 일이라 모두 POST 를 쓴다
export const send = async ( what , body ) => {
    if( EXAMPLE ){
        console.log( "예시 : 서버에 보내지 않음" , what , body );
        return true;
    }
    const response = await client.post( "[경로 미정]" , body );
    return response.data;
}

// ---------- 4. 업무 규정 도우미 ----------

// 규정 묻기 ( 서버1 이 서버3 에 물어 답한다 , 보통 3~10초 · 최대 50초 )
//   kind : "AUTO" 자동 · "LAW" 법률 · "GUIDE" 은행 업무 ( 서버1 RuleKind 와 같다 )
//   caseNo : 지금 보는 사건 번호 ( 사건 화면이 아니면 null )
//   성공 : { answer : "답 글" , laws : [ { lawName , articleNo , title , text , lawDate , score } , ... ] }
//   예시 상태면 서버에 보내지 않고 에러를 던진다 ( 가짜 답은 만들지 않는다 )
export const askRule = async ( question , kind , caseNo ) => {
    if( !SERVER_LOGIN ){ throw new Error( EXAMPLE_TEXT ); }
    const response = await client.post( "/api/staff/rules/ask" , { question , kind , caseNo } );
    return response.data;
}

// 저장된 대화 불러오기 ( 대화방은 직원마다 , 사건마다 따로 )
//   caseNo : 지금 보는 사건 번호 ( null 이면 axios 가 주소에서 빼고 보낸다 → 사건 없는 방 )
//   성공 : { talks : [ { role : "user" | "assistant" , text , laws } , ... ] } ( 오래된 것부터 , 없으면 빈 목록 )
export const readTalks = async ( caseNo ) => {
    if( !SERVER_LOGIN ){ return { talks : [ ] }; }
    const response = await client.get( "/api/staff/rules/talks" , { params : { caseNo } } );
    return response.data;
}

// 저장된 대화 지우기 ( 이 대화방만 , 되돌릴 수 없다 )
export const deleteTalks = async ( caseNo ) => {
    if( !SERVER_LOGIN ){ return { talks : [ ] }; }
    const response = await client.delete( "/api/staff/rules/talks" , { params : { caseNo } } );
    return response.data;
}
