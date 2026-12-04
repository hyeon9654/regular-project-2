package com.bank.internal.member;

import com.bank.internal.member.dto.MemberAddRequest;
import com.bank.internal.member.dto.MemberAddResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 회원 API (서버1만 부름, /internal/** 는 서버1 인증서만 통과)
@RestController                                   // 📦 스프링 제공: 돌려준 값을 JSON으로 바꿔 응답
@RequiredArgsConstructor
@RequestMapping("/internal/members")
class MemberController {

    private final MemberService memberService;

    // 회원 추가
    @PostMapping
    public ResponseEntity<MemberAddResponse> addMember(@Valid @RequestBody MemberAddRequest request) { // @Valid: MemberAddRequest의 검사 어노테이션 실행
        MemberAddResponse response = memberService.addMember(request);
        HttpStatus status = response.created() ? HttpStatus.CREATED : HttpStatus.OK;  // created 값으로 201·200 고르기
        return ResponseEntity.status(status).body(response);
    }
}
