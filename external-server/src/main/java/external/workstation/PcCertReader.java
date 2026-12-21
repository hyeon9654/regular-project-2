package external.workstation;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.web.authentication.preauth.x509.SubjectX500PrincipalExtractor;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.HexFormat;

@Component
public class PcCertReader {

    private static final String CHECK_HEADER = "X-Pc-Verify";   // Nginx가 적어 준 확인 결과
    private static final String CERT_HEADER = "X-Pc-Cert";      // Nginx가 넘겨준 인증서 글자

    private final SubjectX500PrincipalExtractor nameReader = new SubjectX500PrincipalExtractor(); // 인증서에서 CN(이름)을 꺼내 줌

    // 요청에서 PC 인증서 읽기, 없거나 잘못됐으면 null
    public PcCert read(HttpServletRequest request) { // HttpServletRequest : 브라우저가 보낸 요청 전체
        String check = request.getHeader(CHECK_HEADER);         // 확인 결과
        String text = request.getHeader(CERT_HEADER);           // 인증서 글자

        // 1. Nginx가 진짜라고 한 인증서만 읽기
        if (!"SUCCESS".equals(check) || text == null) {
            return null;                                        // 인증서 없음
        }

        try {
            // 2. 주소용으로 바뀐 글자를 원래 글자로 되돌리기 (%0A → 줄바꿈)
            String pem = URLDecoder.decode(text, StandardCharsets.UTF_8);

            // 3. 글자를 인증서 객체로 바꾸기
            X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(pem.getBytes(StandardCharsets.UTF_8)));
            // X509Certificate : 자바에서 인증서를 담는 클래스, X.509는 인증서의 표준 양식 이름
            // CertificateFactory: 글자를 X509Certificate로 바꿔 주는 도구

            // 4. PC 이름 꺼내기
            String name = nameReader.extractPrincipal(cert).toString();

            // 5. 이름과 해시를 같이 주기
            return new PcCert(name, makeHash(cert));
        } catch (GeneralSecurityException | IllegalArgumentException | BadCredentialsException e) {
            return null;                                        // 읽을 수 없는 인증서는 없는 것으로 봄
        }
    }

    // 인증서 전체를 SHA-256 해시 64자리 글자로 바꾸기 (로그인 확인과 발급이 같이 씀)
    public String makeHash(X509Certificate cert) throws GeneralSecurityException {
        byte[] hash = MessageDigest.getInstance("SHA-256")  // 해시 만들기
                .digest(cert.getEncoded());                 // 인증서 전체를 바이트로 바꿔 해시하기
        return HexFormat.of().formatHex(hash);              // 바이트를 64자리 글자로 바꾸기
    }
}