package com.bank.external.idcard;

import com.bank.external.idcard.dto.IdCardReadResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

// 고객 신분증 확인 API (/api/customer/** 는 CUSTOMER 토큰만 통과)
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/customer/id-cards")
class IdCardController {

    private final IdCardService idCardService;

    // 신분증 읽기 (사진 올리면 200 + 이름·생년월일·발급일자)
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)       // MediaType: 파일 업로드 요청만 받겠다는 표시
    public IdCardReadResponse readCard(
            @AuthenticationPrincipal Jwt jwt,                          // 로그인한 사람의 토큰
            @RequestParam IdType idType,                               // 앱이 고른 탭 (RESIDENT / DRIVER, 글자 → enum 자동)
            @RequestPart MultipartFile image) {                        // @RequestPart: 업로드 요청에서 "image" 칸의 파일을 꺼내 줌
        Long memberId = Long.valueOf(jwt.getSubject());                // 토큰 sub = 회원 번호
        return idCardService.readCard(memberId, idType, image);
    }

    // 신분증 확인 ("맞아요" 누름 → 204, 돌려줄 본문 없음)
    @PostMapping("/confirm")                                           // POST /api/customer/id-cards/confirm
    @ResponseStatus(HttpStatus.NO_CONTENT)                             // 성공하면 204 (성공만 알리고 내용은 없음)
    public void confirmCard(@AuthenticationPrincipal Jwt jwt) {        // 본문 없음 (값은 Redis에 이미 있음)
        Long memberId = Long.valueOf(jwt.getSubject());                // 토큰 sub = 회원 번호
        idCardService.confirmCard(memberId);
    }
}