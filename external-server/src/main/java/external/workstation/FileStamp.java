package external.workstation;

import external.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PrivateKey;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;

// CA 개인키 파일을 읽어서, 새 PC 인증서에 서명할 도구를 만들어 주는 클래스
@Slf4j
@Component
@ConditionalOnProperty(name = "pc.ca.type", havingValue = "file", matchIfMissing = true) // 설정이 file이거나 없을 때만 이 클래스를 씀
public class FileStamp implements PcStamp {

    @Value("${pc.ca.key-file:}")                         // 설정값 읽기 (안 적으면 빈 글자)
    private String keyFile;                              // CA 개인키 파일 위치

    @Value("${pc.ca.cert-file:}")                        // 설정값 읽기 (안 적으면 빈 글자)
    private String certFile;                             // CA 인증서 파일 위치

    // 도장 찍는 도구 만들기
    @Override
    public ContentSigner signer() {
        try (PEMParser reader = new PEMParser(Files.newBufferedReader(Path.of(keyFile)))) { // 열쇠 파일의 글자를 읽는 도구
            PrivateKeyInfo info = (PrivateKeyInfo) reader.readObject();          // 파일에서 개인키 정보 꺼내기
            PrivateKey key = new JcaPEMKeyConverter().getPrivateKey(info);       // 자바가 쓰는 개인키 객체로 바꾸기
            return new JcaContentSignerBuilder("SHA256withRSA").build(key);      // 이 열쇠로 서명하는 도구 만들기
        } catch (IOException | OperatorCreationException e) {
            log.error("CA 개인키를 읽지 못했습니다", e);                            // 자세한 원인은 로그에만 남기기
            throw new BusinessException(WorkstationErrorCode.CERT_MAKE_FAIL);    // 화면에는 짧은 문구만
        }
    }

    // CA 인증서 읽기
    @Override
    public X509Certificate caCert() {
        try (InputStream file = Files.newInputStream(Path.of(certFile))) {       // 인증서 파일 열기
            return (X509Certificate) CertificateFactory.getInstance("X.509")     // 파일 내용을 인증서 객체로 바꾸는 도구
                    .generateCertificate(file);
        } catch (IOException | CertificateException e) {
            log.error("CA 인증서를 읽지 못했습니다", e);                            // 자세한 원인은 로그에만 남기기
            throw new BusinessException(WorkstationErrorCode.CERT_MAKE_FAIL);    // 화면에는 짧은 문구만
        }
    }
}