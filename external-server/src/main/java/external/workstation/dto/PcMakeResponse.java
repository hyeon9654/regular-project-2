package external.workstation.dto;

// 서버1 → 직원 웹: 새 PC 인증서 파일과 비밀번호
public record PcMakeResponse(
        String name,                     // PC 이름
        String password,                 // pfx 비밀번호, 이 답에서 한 번만 보여 줌
        byte[] file                      // pfx 파일 내용 (JSON에서는 Base64 글자로 바뀜)
) {
}