package internal.ledger;

import internal.ledger.dto.LedgerEntryResponse;
import internal.ledger.dto.LedgerTransferRequest;
import internal.security.SecurityConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
class LedgerTransferController {
    private final LedgerService ledger;
    private final boolean writeEnabled;

    LedgerTransferController(LedgerService ledger, @Value("${fink.ledger.write.enabled:false}") boolean writeEnabled) {
        this.ledger = ledger;
        this.writeEnabled = writeEnabled;
    }

    @PostMapping(SecurityConfig.TRANSFER_PATH)
    LedgerEntryResponse transfer(@RequestHeader(value = "X-Ledger-Member", required = false) Long member,
                                 @RequestBody LedgerTransferRequest request) {
        if (!writeEnabled) throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        if (member == null || member <= 0 || !"이체".equals(request.getRequestType())) {
            throw new LedgerException(LedgerErrorCode.INVALID_INPUT);
        }
        return ledger.create(member, request);
    }
}
