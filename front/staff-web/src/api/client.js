import axios from "axios";

// 예시 값으로 화면만 보는 상태
//   true  : 서버에 요청하지 않고 data 폴더의 예시 값을 쓴다
//   false : 서버1 API 를 부른다 ( api/staffApi.js , api/marketApi.js 의 [경로 미정] 자리를 먼저 채운다 )
export const EXAMPLE = true;

// 예시 상태에서 버튼을 눌렀을 때 보여 줄 글
export const EXAMPLE_TEXT = "예시 화면이라 서버에 보내지 않았습니다. API 주소가 정해지면 연결합니다.";

// 서버1(external-server)에 보낼 때 함께 쓰는 설정
//   withCredentials : 쿠키( accessToken , XSRF-TOKEN )를 함께 보낸다
//   xsrfCookieName  : 서버1 CsrfController 가 내려 주는 쿠키 이름
//   xsrfHeaderName  : 서버1 SecurityConfig 가 확인하는 머리글 이름 ( axios 가 쿠키 값을 넣어 준다 )
const client = axios.create( {
    baseURL : "" ,                       // vite.config.js 의 proxy 가 8080 으로 넘긴다
    withCredentials : true ,
    withXSRFToken : true ,
    xsrfCookieName : "XSRF-TOKEN" ,
    xsrfHeaderName : "X-XSRF-TOKEN"
} );

// 앱을 켤 때 한 번 : GET /csrf 를 불러 XSRF-TOKEN 쿠키를 받아 둔다
export const getCsrf = async ( ) => {
    if( EXAMPLE ){ return; }
    await client.get( "/csrf" );
}

export default client;
