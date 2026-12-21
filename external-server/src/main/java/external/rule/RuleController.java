package external.rule;

import external.rule.dto.RuleAskRequest;
import external.rule.dto.RuleAskResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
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

    // 규정을 묻고 답과 찾은 조항 받기
    @PostMapping("/ask")
    public RuleAskResponse ask(@Valid @RequestBody RuleAskRequest body) {   // 질문이 비었거나 500자 넘으면 400
        return ruleAskService.ask(body);                                     // 503·502는 서비스가 던짐
    }
}