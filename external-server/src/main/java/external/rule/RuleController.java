package external.rule;

import external.rule.dto.RuleAskRequest;
import external.rule.dto.RuleAskResponse;
import external.rule.dto.TalkList;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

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


    // 대화 불러오기 (사건 화면이 아니면 caseNo 없이 부름)
    @GetMapping("/talks")
    public TalkList readTalks(@RequestParam(required = false) String caseNo,   // 주소 뒤 ?caseNo= 값 (없어도 됨)
                              @AuthenticationPrincipal Jwt jwt) {
        long employeeId = Long.parseLong(jwt.getSubject());                    // 토큰에서 직원 번호 꺼내기
        return ruleAskService.readTalks(caseNo, employeeId);                   // 대화 불러와서 돌려주기
    }


    // 대화 지우기 (빈 목록이 돌아옴)
    @DeleteMapping("/talks")
    public TalkList deleteTalks(@RequestParam(required = false) String caseNo,   // 주소 뒤 ?caseNo= 값 (없어도 됨)
                                @AuthenticationPrincipal Jwt jwt) {
        long employeeId = Long.parseLong(jwt.getSubject());                      // 토큰에서 직원 번호 꺼내기
        return ruleAskService.deleteTalks(caseNo, employeeId);                   // 대화 지우고 빈 목록 돌려주기
    }
}