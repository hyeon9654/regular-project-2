package external.member.dto;

// 서버2에 보내는 이메일·주소 바꾸기 요청 (PIN은 빼고)
public record InternalInfoRequest(
        String email,                             // 새 이메일
        String address                            // 새 주소
) {
    public static InternalInfoRequest from(InfoChangeRequest request) { // 앱 요청 → 서버2 요청으로 옮겨 담기
        return new InternalInfoRequest(request.email(), request.address()); // PIN만 버리고 두 칸 복사
    }
}