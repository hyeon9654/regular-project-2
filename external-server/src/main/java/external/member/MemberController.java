package external.member;

import external.member.dto.InfoChangeRequest;
import external.member.dto.MyInfoResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

// 고객 내 정보 API (/api/customer/** 는 CUSTOMER 토큰만 통과)
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/customer/me")
class MemberController {

    private final MemberService memberService;

    // 내 정보 보기 (200)
    @GetMapping
    public MyInfoResponse findMyInfo(@AuthenticationPrincipal Jwt jwt) {
        Long memberId = Long.valueOf(jwt.getSubject());                    // 토큰 sub = 회원 번호 (남의 것은 못 봄)
        return memberService.findMyInfo(memberId);                         // 그대로 200
    }

    // 이메일·주소 바꾸기 (200 + 바뀐 정보)
    @PutMapping
    public MyInfoResponse changeMyInfo(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody InfoChangeRequest request) {               // pin·email·address 형식 검사 (틀리면 400)
        Long memberId = Long.valueOf(jwt.getSubject());                    // 앱이 보낸 회원 번호는 안 믿고 토큰에서
        return memberService.changeMyInfo(memberId, request);              // 바뀐 정보 200
    }
}