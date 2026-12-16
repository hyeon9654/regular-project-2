package external.incident.explanation;

import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.common.log.LoginPerson;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/customer")
public class ExplanationController {
    private final ExplanationService explanations;

    @GetMapping("/explanations")
    public List<ExplanationService.CustomerCase> cases() {
        return explanations.casesForCustomer(memberId());
    }

    @GetMapping("/explanations/{caseNo}")
    public ExplanationService.CustomerCaseDetail caseDetail(@PathVariable("caseNo") String caseNo) {
        return explanations.caseForCustomer(memberId(), caseNo);
    }

    @PostMapping(path = "/incidents/{caseNo}/explanations", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ExplanationService.Receipt submit(@PathVariable("caseNo") String caseNo,
                                             @RequestParam("relationship") String relationship,
                                             @RequestParam("narrative") String narrative,
                                             @RequestParam("agreed") boolean agreed,
                                             @RequestPart("files") List<MultipartFile> files) {
        return explanations.submit(caseNo, memberId(), relationship.strip(), narrative.strip(), agreed, files);
    }

    private long memberId() {
        Long id = LoginPerson.findNow().memberId();
        if (id == null || id <= 0) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        }
        return id;
    }
}
