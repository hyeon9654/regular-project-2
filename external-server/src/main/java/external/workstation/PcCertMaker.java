package external.workstation;

import external.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.springframework.stereotype.Component;

import javax.security.auth.x500.X500Principal;
import java.io.IOException;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

// 새 PC의 열쇠와 인증서를 만드는 부품
@Slf4j
@Component
@RequiredArgsConstructor
public class PcCertMaker {

    private final PcStamp pcStamp;                           // CA 도장

    // PC 이름을 받아 열쇠와 인증서 만들기
    public PcKit make(String name) {
        try {
            // 1. 새 PC의 열쇠 한 쌍 만들기
            KeyPairGenerator keyMaker = KeyPairGenerator.getInstance("RSA"); // 열쇠를 만드는 도구
            keyMaker.initialize(2048);                                       // 열쇠 길이 2048비트
            KeyPair keys = keyMaker.generateKeyPair();                       // 개인키와 공개키 한 쌍

            // 2. 쓸 수 있는 기간 정하기
            X509Certificate ca = pcStamp.caCert();                           // CA의 인증서
            Date start = Date.from(Instant.now().minus(Duration.ofMinutes(5))); // 5분 전부터 (PC 시계가 조금 달라도 되게)
            Date end = Date.from(Instant.now().plus(Duration.ofDays(365)));  // 1년 뒤까지
            if (end.after(ca.getNotAfter())) {                               // CA보다 늦게 끝나면
                end = ca.getNotAfter();                                      // CA가 끝나는 날로 맞추기
            }

            // 3. 신청서에 내용 적기
            BigInteger number = new BigInteger(128, new SecureRandom());     // 인증서 일련번호 (무작위)
            JcaX509v3CertificateBuilder paper = new JcaX509v3CertificateBuilder( // 인증서 내용을 적는 종이
                    ca, number, start, end,                                  // 발급한 곳, 번호, 시작, 끝
                    new X500Principal("CN=" + name), keys.getPublic());      // PC 이름, PC의 공개키
            paper.addExtension(Extension.basicConstraints, true,
                    new BasicConstraints(false));                            // 이 인증서로 다른 인증서에 도장 못 찍음
            paper.addExtension(Extension.keyUsage, true,
                    new KeyUsage(KeyUsage.digitalSignature));                // 열쇠는 서명하는 데만 씀
            paper.addExtension(Extension.extendedKeyUsage, false,
                    new ExtendedKeyUsage(KeyPurposeId.id_kp_clientAuth));    // 접속하는 쪽을 증명하는 데만 씀

            // 4. CA 도장을 찍어 인증서 완성하기
            X509Certificate cert = new JcaX509CertificateConverter()         // 자바 인증서 객체로 바꾸는 도구
                    .getCertificate(paper.build(pcStamp.signer()));          // build: 내용에 도장 찍기
            return new PcKit(keys.getPrivate(), cert);                       // 개인키와 인증서를 같이 주기
        } catch (GeneralSecurityException | IOException e) {
            log.error("PC 인증서를 만들지 못했습니다", e);                      // 자세한 원인은 로그에만 남기기
            throw new BusinessException(WorkstationErrorCode.CERT_MAKE_FAIL); // 화면에는 짧은 문구만
        }
    }
}