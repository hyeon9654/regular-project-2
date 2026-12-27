package internal.member.dto;

// 내 정보 답 (서버2 → 서버1, 회원 + 최신 판)
public record ProfileResponse(
        String memberNo,                          // 회원 코드 (M-20261211-1234)
        String name,                              // 이름 (안 바뀜)
        String phone,                             // 연락처 (최신 판)
        String email,                             // 이메일 (없으면 null)
        String address,                           // 주소 (최신 판)
        Integer profileVersion
) {
    public ProfileResponse(String memberNo,String name,String phone,String email,String address){this(memberNo,name,phone,email,address,null);}
}
