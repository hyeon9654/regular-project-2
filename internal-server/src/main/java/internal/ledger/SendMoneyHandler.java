package internal.ledger;

import internal.common.exception.BusinessException;
import internal.common.exception.CommonErrorCode;
import internal.ledger.dto.LedgerEntryResponse;
import internal.ledger.dto.LedgerTransferRequest;
import internal.queue.QueueHandler;
import internal.queue.QueueJson;
import internal.queue.QueueMessage;
import internal.queue.QueueReply;
import internal.queue.QueueTypes;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;

// 큐 처리기: 돈 보내기 (예전 POST /internal/ledger/transfers 가 하던 일)
// 서버1은 마감 없는 submit 으로 보낸다 → 예상 못 한 오류(DB 끊김 등)면 QueueWorker가 30초 뒤 같은 요청을 다시 맡김.
// 같은 requestNo 는 LedgerService.create 가 알아보고 처음 결과를 그대로 돌려주므로 돈이 두 번 나가지 않는다.
@Component                                                           // 스프링이 만들어 둠 → QueueWorker가 모아 감
class SendMoneyHandler implements QueueHandler {                     // 처리기 약속을 지킴

    private final LedgerService ledgerService;                       // 실제 원장 기록은 원장 서비스가 함
    private final QueueJson queueJson;                               // 본문 풀기·답 만들기 도구
    private final boolean writeOn;                                   // 원장 쓰기를 켰는지 (예전 컨트롤러와 같은 설정)
    private final SecretKeySpec payloadKey;

    SendMoneyHandler(LedgerService ledgerService, QueueJson queueJson,
                     @Value("${fink.ledger.write.enabled:false}") boolean writeOn,
                     @Value("${fink.ledger.payload-key:}") String encodedKey) {
        this.ledgerService = ledgerService;
        this.queueJson = queueJson;
        this.writeOn = writeOn;
        this.payloadKey = writeOn ? payloadKey(encodedKey) : null;
    }

    @Override
    public String type() {
        return QueueTypes.SEND_MONEY;                                // 나는 "SEND_MONEY" 담당
    }

    @Override
    public QueueReply handle(QueueMessage message) {
        Long memberId = message.memberId();                          // 누가 보내는지 (자기 계좌에서만 나가게)
        if (memberId == null || memberId <= 0) {                     // 누구인지 없거나 이상하면
            throw new BusinessException(CommonErrorCode.INVALID_INPUT); // 400
        }
        // 읽기용 설정만으로는 원장 쓰기를 열지 않는다 (예전 컨트롤러 62줄과 같음)
        if (!writeOn) {
            throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY); // 503
        }
        LedgerTransferRequest request = queueJson.read(open(message), LedgerTransferRequest.class);
        LedgerEntryResponse result = ledgerService.create(memberId, request); // 잔액 부족 409·비밀번호 틀림 403 등은 실패 답으로
        return QueueReply.ok(200, queueJson.write(result));          // 기록된 거래를 글자로 바꿔 성공 답 (비밀번호는 답에 안 들어감)
    }

    private SecretKeySpec payloadKey(String encodedKey) {
        try {
            byte[] key = Base64.getDecoder().decode(encodedKey);
            if (key.length == 32) return new SecretKeySpec(key, "AES");
        } catch (IllegalArgumentException ignored) {
            // Keep the configured value out of startup errors.
        }
        throw new IllegalStateException("원장 메시지 암호화 키 설정을 확인하세요");
    }

    private String open(QueueMessage message) {
        try {
            byte[] packet = Base64.getDecoder().decode(queueJson.read(message.body(), String.class));
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, payloadKey, new GCMParameterSpec(128, packet, 0, 12));
            cipher.updateAAD(("SEND_MONEY:v1:" + message.id() + ":" + message.memberId())
                    .getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(packet, 12, packet.length - 12), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException | GeneralSecurityException error) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
    }
}
