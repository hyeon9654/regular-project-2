// 회원 앱 내려받기 주소 ( S3 에 둔 앱 파일을 CloudFront 로 내보낸다 , deploy/aws/app-download.yaml )
//   주소를 바꾸면 public/app-qr.svg 도 다시 만든다
const APP_URL = "https://d2gjklqui85t4.cloudfront.net/fink.apk";

// 체험용 고객의 번호 ( 저장소에 적지 않고 빌드할 때 넣는다 , 안 넣으면 화면에 안 나온다 )
const APP_PIN = import.meta.env.VITE_APP_PIN;                               // 간편비밀번호 6자리
const APP_ACCOUNT_PASSWORD = import.meta.env.VITE_APP_ACCOUNT_PASSWORD;     // 계좌 비밀번호 4자리

// 로그인 화면 옆 여백의 회원 앱 QR ( 휴대폰으로 열었으면 아래 글자를 눌러 바로 받는다 )
export default function AppDownload( ){
    return (
        <aside className="app-down">
            <b>회원 앱 받기</b>
            <img src="/app-qr.svg" alt="회원 앱 내려받기 QR 코드" />
            <p>휴대폰 카메라로 찍으면 바로 내려받습니다. 안드로이드 전용입니다.</p>
            <a href={APP_URL}>앱 파일 내려받기</a>
            { APP_PIN && APP_ACCOUNT_PASSWORD ? (
                <div className="app-num">
                    <span>간편비밀번호 6자리 : {APP_PIN}</span>
                    <span>계좌 비밀번호 4자리 : {APP_ACCOUNT_PASSWORD}</span>
                </div>
            ) : null }
        </aside>
    );
}
