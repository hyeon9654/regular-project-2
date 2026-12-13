package external.account;

import external.account.dto.AccountOpenRequest;
import external.account.dto.AccountOpenResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

// 고객 계좌 API (/api/customer/** 는 CUSTOMER 토큰만 통과)
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/customer/accounts")
class AccountController {

    private final AccountService accountService;

    // 계좌 개설 (성공하면 201 + 계좌번호·잔액)
    @PostMapping
    public ResponseEntity<AccountOpenResponse> openAccount(
            @AuthenticationPrincipal Jwt jwt,                          // @AuthenticationPrincipal: 로그인한 사람 정보(여기선 토큰)를 꺼내 줌
            @Valid @RequestBody AccountOpenRequest request) {          // 앱이 보낸 pin·accountPassword (형식 검사)
        Long memberId = Long.valueOf(jwt.getSubject());                // 토큰 sub = 회원 번호 (앱이 보낸 값은 안 믿음)
        AccountOpenResponse response = accountService.openAccount(memberId, request);  // 개설 (또는 접수)
        if (response.accountNo() == null) {                            // 계좌번호가 없음 = 접수만 됨
            return ResponseEntity.accepted().body(response);           // 202 Accepted: 받았고 처리 중
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(response);   // 201 Created: 새로 만들었음
    }

    // 접수된 계좌 개설 확인 (끝났으면 201 + 계좌번호, 아직이면 202 + 요청번호, 없으면 404)
    @GetMapping("/open")
    public ResponseEntity<AccountOpenResponse> findOpen(@AuthenticationPrincipal Jwt jwt) {
        Long memberId = Long.valueOf(jwt.getSubject());                // 토큰 sub = 회원 번호 (남의 것은 못 봄)
        AccountOpenResponse response = accountService.findOpen(memberId);   // 개설 상태 확인 (끝났으면 마무리)
        if (response.accountNo() == null) {                            // 아직 처리 중
            return ResponseEntity.accepted().body(response);           // 202
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(response);   // 201 이제 만들어졌음
    }
}