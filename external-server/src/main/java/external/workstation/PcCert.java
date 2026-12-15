package external.workstation;

// 인증서에서 꺼낸 값 두 개
public record PcCert(
        String name,                     // PC 이름 (BANK-PC-001)
        String hash                      // 인증서 SHA-256 해시 64자리
) {
}