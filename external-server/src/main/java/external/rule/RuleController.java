package external.rule;

import external.rule.dto.RuleAskRequest;
import external.rule.dto.RuleAskResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 업무 규정 도우미 주소 (/api/staff/** 는 STAFF 토큰만 통과, 아니면 403)
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/staff/rules")
public class RuleController {

    private final RuleAskService ruleAskService;    // 서버3에 규정 묻기

    @PostMapping("/ask")
    public RuleAskResponse ask(@Valid @RequestBody RuleAskRequest body,
                               @AuthenticationPrincipal Jwt jwt) {
        long employeeId = Long.parseLong(jwt.getSubject());                  // 토큰에서 직원 번호 꺼내기
        return ruleAskService.ask(body, employeeId);                         // 질문과 직원 번호 넘기기
    }

}