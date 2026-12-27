package external.credit;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import java.util.Map;

/** Protected by the dedicated X509 security chain, not user-supplied identity headers. */
@RestController
public class CreditPlatformInternalController {
    private final CreditPlatformSnapshotService snapshots;
    public CreditPlatformInternalController(CreditPlatformSnapshotService snapshots){this.snapshots=snapshots;}
    @GetMapping("/internal/credit-platform/customers/{member}")
    public CreditPlatformSnapshotService.Snapshot read(@PathVariable long member){return snapshots.read(member);}
    @ExceptionHandler(CreditIdentityClient.Failure.class)
    public ResponseEntity<Map<String,String>> failure(CreditIdentityClient.Failure e){return ResponseEntity.status(e.status).body(Map.of("code",e.code,"message","Platform evidence unavailable"));}
}
