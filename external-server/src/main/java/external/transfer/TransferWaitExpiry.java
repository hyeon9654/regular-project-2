package external.transfer;

import external.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.List;

/** 계좌 비밀번호 확인을 끝내지 않아 '처리중'으로 남은 요청을 거절로 끝낸다. 은행에 보냈을 수 있는 요청은 건드리지 않는다. */
@Slf4j
public class TransferWaitExpiry {
    private final TransferJournal journal;
    private final long minutes;

    TransferWaitExpiry(TransferJournal journal, long minutes) {
        if (minutes < 0 || minutes > 1440) throw new IllegalArgumentException("비밀번호 대기 시간은 0부터 1440분까지입니다");
        this.journal = journal;
        this.minutes = minutes;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void closeOldRequests() {
        if (minutes == 0) return;
        List<String> waiting = journal.waitingLongerThan(minutes, 100);
        for (String requestNo : waiting) {
            try {
                journal.closeWaiting(requestNo, TransferErrorCode.AUTH_WAIT_EXPIRED);
                log.info("transfer_wait outcome=expired requestNo={}", requestNo);
            } catch (BusinessException changed) {
                // 고르는 사이에 고객이 이어서 진행했거나 사건이 등록됐다. 그대로 둔다.
                log.info("transfer_wait outcome=kept requestNo={}", requestNo);
            }
        }
    }
}
