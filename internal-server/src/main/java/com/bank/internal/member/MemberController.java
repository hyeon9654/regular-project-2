package com.bank.internal.member;

import com.bank.internal.member.dto.MemberAddRequest;
import com.bank.internal.member.dto.MemberAddResponse;
import com.bank.internal.member.dto.SamePersonRequest;
import com.bank.internal.member.dto.SamePersonResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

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

    // 같은 사람인지 확인 (200 + same true/false)
    @PostMapping("/{memberId}/same-person")                         // 주소 안의 {memberId} 자리
    public SamePersonResponse checkSamePerson(
            @PathVariable Long memberId,
            @Valid @RequestBody SamePersonRequest request) {           // 이름·생년월일 (비었으면 400)
        return memberService.checkSamePerson(memberId, request);
    }
}
