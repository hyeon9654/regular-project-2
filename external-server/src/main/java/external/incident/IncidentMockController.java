// Mock api 컨트롤러
package external.incident;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("local")
@RequiredArgsConstructor
@RequestMapping("/api/staff/incidents")
public class IncidentMockController {
    private final IncidentService incidentService;
    
    // incident 생성(transfer 데이터에서 임의로 뽑아옴.)
    // RQ-20260302-000000 테스트용 번호
    @PostMapping("/mock-detections")
    public ResponseEntity<IncidentService.MockDetectionResult> detect(
            @Valid @RequestBody MockDetectionRequest request) {
        var result = incidentService.registerMockDetection(request.requestNo(), request.riskLevel());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result);
    }

    public record MockDetectionRequest(@NotBlank @Size(max = 30) String requestNo, String riskLevel) {
    }
}
