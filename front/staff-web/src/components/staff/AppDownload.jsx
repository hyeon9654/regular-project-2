// 회원 앱 내려받기 주소 ( S3 에 둔 앱 파일을 CloudFront 로 내보낸다 , deploy/aws/app-download.yaml )
//   주소를 바꾸면 public/app-qr.svg 도 다시 만든다
const APP_URL = "https://d2gjklqui85t4.cloudfront.net/fink.apk";

// 로그인 화면 옆 여백의 회원 앱 QR ( 휴대폰으로 열었으면 아래 글자를 눌러 바로 받는다 )
export default function AppDownload( ){
    return (
        <aside className="app-down">
            <b>회원 앱 받기</b>
            <img src="/app-qr.svg" alt="회원 앱 내려받기 QR 코드" />
            <p>휴대폰 카메라로 찍으면 바로 내려받습니다. 안드로이드 전용입니다.</p>
            <a href={APP_URL}>앱 파일 내려받기</a>
        </aside>
    );
}
