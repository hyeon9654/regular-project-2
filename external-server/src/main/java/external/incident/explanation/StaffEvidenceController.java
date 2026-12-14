package external.incident.explanation;

import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.common.log.LoginPerson;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/staff")
public class StaffEvidenceController {
    private final ExplanationService explanations;

    @GetMapping("/explanations")
    public ResponseEntity<List<ExplanationService.ReviewCase>> cases() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(explanations.casesForReview(employeeId()));
    }

    @GetMapping("/incidents/{caseNo}/evidence")
    public ResponseEntity<List<ExplanationService.ReviewFile>> list(@PathVariable("caseNo") String caseNo) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(explanations.filesForReview(caseNo, employeeId()));
    }

    @GetMapping("/incidents/{caseNo}/evidence/{fileId}")
    public ResponseEntity<Resource> download(@PathVariable("caseNo") String caseNo,
                                             @PathVariable("fileId") long fileId) {
        var file = explanations.downloadForReview(caseNo, employeeId(), fileId);
        String disposition = ContentDisposition.attachment()
                .filename(file.fileName(), StandardCharsets.UTF_8).build().toString();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition)
                .body(file.resource());
    }

    private long employeeId() {
        Long id = LoginPerson.findNow().employeeId();
        if (id == null || id <= 0) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        }
        return id;
    }
}
