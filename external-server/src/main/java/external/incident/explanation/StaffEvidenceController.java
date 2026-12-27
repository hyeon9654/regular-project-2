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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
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

    private final ReviewWorkflow workflow;

    @GetMapping("/review-reports")
    public ResponseEntity<List<ReviewWorkflow.ReportItem>> reports(
            @RequestParam(value="leader", defaultValue="false") boolean leader) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(workflow.reports(employeeId(), leader));
    }

    @GetMapping("/review-reports/{id}")
    public ResponseEntity<ReviewWorkflow.ReportDetail> report(@PathVariable("id") long id,
            @RequestParam(value="leader", defaultValue="false") boolean leader) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(workflow.report(id, employeeId(), leader));
    }

    @GetMapping("/reviews")
    public ResponseEntity<List<ReviewWorkflow.QueueItem>> queue(
            @RequestParam(value="leader", defaultValue="false") boolean leader) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(workflow.queue(employeeId(),leader));
    }

    @GetMapping("/reviews/{no}")
    public ResponseEntity<ReviewWorkflow.Review> review(@PathVariable("no") String no,
            @RequestParam(value="leader", defaultValue="false") boolean leader) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(workflow.review(no,employeeId(),leader));
    }

    @PostMapping("/reviews/{no}/claim")
    public void claim(@PathVariable("no") String no) {
        workflow.claim(no,employeeId());
    }

    @PostMapping("/reviews/{no}/request")
    public void request(@PathVariable("no") String no, @RequestParam("eventId") long eventId) {
        workflow.request(no,employeeId(),eventId);
    }

    @PostMapping("/reviews/{no}/false-positive")
    public void closeFalsePositive(@PathVariable("no") String no, @RequestParam("eventId") long eventId) {
        workflow.closeFalsePositive(no,employeeId(),eventId);
    }

    @PostMapping("/reviews/{no}/compare")
    public ResponseEntity<Void> compare(@PathVariable("no") String no, @RequestParam("eventId") long eventId) {
        workflow.retryAnalysis(no,employeeId(),eventId);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/reviews/{no}/reports")
    public void submit(@PathVariable("no") String no, @RequestBody ReviewWorkflow.Draft draft) {
        workflow.submit(no,employeeId(),draft);
    }

    @PostMapping("/reviews/{no}/reports/{id}/decision")
    public void decide(@PathVariable("no") String no, @PathVariable("id") long id,
                       @RequestBody ReviewWorkflow.Decision decision) {
        workflow.decide(no,employeeId(),id,decision);
    }

    private long employeeId() {
        Long id = LoginPerson.findNow().employeeId();
        if (id == null || id <= 0) {
            throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
        }
        return id;
    }
}
