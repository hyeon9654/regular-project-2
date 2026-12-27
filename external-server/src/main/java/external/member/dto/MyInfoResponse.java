package external.member.dto;

// 내 정보 답 (서버2 → 서버1 → 앱)
public record MyInfoResponse(
        String memberNo,                          // 회원 코드
        String name,                              // 이름
        String phone,                             // 연락처
        String email,                             // 이메일 (없으면 null)
        String address,                           // 주소
        Integer profileVersion
) {
    public MyInfoResponse(String memberNo,String name,String phone,String email,String address){this(memberNo,name,phone,email,address,null);}
}
