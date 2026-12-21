package external.workstation;

import java.security.PrivateKey;
import java.security.cert.X509Certificate;

// 새 PC에 줄 것 묶음 (P7에서 pfx 파일 하나로 묶음)
public record PcKit(
        PrivateKey privateKey,           // 새 PC의 개인키 (저장하거나 로그에 찍지 않기)
        X509Certificate cert             // 새 PC의 인증서 (CA 도장이 찍힌 것)
) {
}