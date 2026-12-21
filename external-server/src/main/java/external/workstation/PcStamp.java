package external.workstation;

import org.bouncycastle.operator.ContentSigner;

import java.security.cert.X509Certificate;

// PC 인증서에 CA 도장을 찍는 부품의 약속 (로컬은 파일, 배포는 KMS로 바꿔 끼울 수 있음)
public interface PcStamp {

    ContentSigner signer();              // Bouncy Castle 제공: 내용을 받아 서명(도장)을 만들어 주는 도구

    X509Certificate caCert();            // CA의 인증서 (새 인증서의 "발급한 곳" 칸에 적을 이름을 여기서 꺼냄)
}