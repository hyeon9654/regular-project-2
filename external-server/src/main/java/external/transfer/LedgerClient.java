package external.transfer;

import external.common.exception.BusinessException;
import external.common.exception.InternalErrorCode;
import external.account.dto.AccountSummary;
import external.queue.LedgerQueue;
import external.queue.QueueAnswerException;
import external.queue.QueueTypes;
import external.transfer.dto.TransferCreateRequest;
import external.transfer.dto.LedgerResult;
import external.transfer.dto.LedgerPosting;
import external.transfer.dto.HistoryAsk;
import external.transfer.dto.CopyAsk;
import external.transfer.dto.PostingAsk;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslOptions;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

// 설정에 지정한 서버만 호출하고 리다이렉트를 따라가지 않는다.
public class LedgerClient {
    // 받는 사람 찾기: 서버2에 FIND_RECIPIENT 로 묻는다 (계좌번호 형식 틀림 400, 없으면 404, 그 밖의 실패는 "지금 찾을 수 없음")
    public external.transfer.dto.RecipientResponse recipient(Long member,String no) {
        external.transfer.dto.RecipientResponse row;
        try {
            row = queue.ask(QueueTypes.FIND_RECIPIENT, member, Map.of("accountNo", no),
                    external.transfer.dto.RecipientResponse.class);          // 본문 {"accountNo": "..."}
        } catch (QueueAnswerException error) {                               // 서버2가 실패로 답함
            BusinessException translated = toError(error);                   // 서버2 코드 → 서버1 에러
            if (translated.getErrorCode() == TransferErrorCode.RESOURCE_NOT_FOUND
                    || translated.getErrorCode() == TransferErrorCode.LEDGER_INVALID_INPUT) {
                throw translated;                                            // 없는 계좌·틀린 형식은 고객에게 그대로 알림
            }
            throw new BusinessException(TransferErrorCode.RECIPIENT_UNAVAILABLE);
        } catch (BusinessException error) {                                  // 5초 안에 답 없음(LEDGER_DOWN)·답이 깨짐(LEDGER_BAD_ANSWER)
            throw new BusinessException(TransferErrorCode.RECIPIENT_UNAVAILABLE);
        }
        return checkedRecipient(row);                                        // 이름이 가려져 왔는지 등 모양 검사
    }

    // 최근 보낸 받는 사람 목록: 서버2에 FIND_RECENT 로 묻는다 (어떤 실패든 "지금 찾을 수 없음")
    public List<external.transfer.dto.RecipientResponse> recentRecipients(Long member) {
        external.transfer.dto.RecipientResponse[] rows;
        try {
            rows = queue.ask(QueueTypes.FIND_RECENT, member, Map.of(),
                    external.transfer.dto.RecipientResponse[].class);        // 본문은 빈 {} (누구인지는 member로 감)
        } catch (QueueAnswerException | BusinessException error) {           // 실패 답·답 없음·깨진 답
            throw new BusinessException(TransferErrorCode.RECIPIENT_UNAVAILABLE);
        }
        if(rows==null || rows.length>10) throw new BusinessException(TransferErrorCode.RECIPIENT_UNAVAILABLE);
        var unique=new java.util.HashSet<String>();
        for(var row:rows) { checkedRecipient(row); if(!unique.add(row.accountNo())) throw new BusinessException(TransferErrorCode.RECIPIENT_UNAVAILABLE); }
        return Arrays.asList(rows);
    }

    private external.transfer.dto.RecipientResponse checkedRecipient(external.transfer.dto.RecipientResponse row) {
        if(row==null || row.accountNo()==null || row.accountNo().length()>20 || !row.accountNo().matches("[0-9]+(-[0-9]+)*")
                || row.name()==null || !row.name().contains("*")) throw new BusinessException(TransferErrorCode.RECIPIENT_UNAVAILABLE);
        return row;
    }
    private final RestClient http;
    private final LedgerQueue queue;                                // 서버2에 Redis 큐로 묻는 도구 (옮긴 메서드부터 씀)

    // 내 계좌 목록 찾기: 서버2에 FIND_ACCOUNTS 로 묻는다 (5초 안에 답 없으면 LedgerQueue가 503 LEDGER_DOWN)
    public List<AccountSummary> accounts(Long member) {
        AccountSummary[] rows;
        try {
            rows = queue.ask(QueueTypes.FIND_ACCOUNTS, member, Map.of(), AccountSummary[].class); // 본문은 빈 {} (누구인지는 member로 감)
        } catch (QueueAnswerException error) {                       // 서버2가 실패로 답함 (회원 번호가 이상함 등)
            throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER); // 502: 서버1이 보낸 값이 틀린 것이라 고객 잘못이 아님
        }
        if (rows == null) throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);
        long previous = 0;
        for (AccountSummary row : rows) {
            if (row == null || row.accountId() == null || row.accountId() <= previous
                    || row.accountNo() == null || row.accountNo().isBlank() || row.accountNo().length() > 20) {
                throw new BusinessException(InternalErrorCode.LEDGER_BAD_ANSWER);
            }
            previous = row.accountId();
        }
        return Arrays.asList(rows);
    }

    LedgerClient(String baseUrl, RestClient.Builder builder, SslBundle bundle, LedgerQueue queue) {
        this.queue = queue;                                         // 큐 도구 담기
        URI endpoint = ledgerEndpoint(baseUrl);
        SSLContext tls = bundle.createSslContext();
        SSLParameters parameters = tls.getDefaultSSLParameters();
        parameters.setEndpointIdentificationAlgorithm("HTTPS");
        SslOptions options = bundle.getOptions();
        if (options.getEnabledProtocols() != null) {
            parameters.setProtocols(options.getEnabledProtocols());
        }
        if (options.getCiphers() != null) {
            parameters.setCipherSuites(options.getCiphers());
        }
        HttpClient transport = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
                .sslContext(tls).sslParameters(parameters)
                .followRedirects(HttpClient.Redirect.NEVER).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(transport);
        factory.setReadTimeout(Duration.ofSeconds(5));
        http = builder.clone().baseUrl("https://" + endpoint.getRawAuthority()).requestFactory(factory).build();
    }

    // 격리 회귀 실행기가 제공하는 클라이언트도 같은 요청과 응답 검사를 사용한다.
    LedgerClient(RestClient http) {
        this.http = http;
        this.queue = null;                                          // 옛 HTTP 시험용 (R12에서 이 생성자와 함께 지움)
    }

    // 큐로 옮긴 메서드를 시험할 때 쓴다 (R12에서 HTTP를 지우면 이 모양만 남음)
    LedgerClient(LedgerQueue queue) {
        this.http = null;
        this.queue = queue;
    }

    private static URI ledgerEndpoint(String baseUrl) {
        URI uri;
        try {
            uri = URI.create(baseUrl == null ? "" : baseUrl);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("원장 서버 주소 형식을 확인하세요");
        }
        String path = uri.getRawPath();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getPort() == 0 || uri.getPort() > 65535
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || (path != null && !path.isEmpty() && !"/".equals(path))) {
            throw new IllegalArgumentException("원장 서버 주소에는 HTTPS 호스트와 포트만 지정하세요");
        }
        return uri;
    }

    // 돈 보내기: 서버2에 SEND_MONEY 를 마감 없는 submit 으로 맡긴다 (5초가 지나도 스트림에서 안 지움 → 서버2가 꼭 처리)
    // 5초 안에 결과를 못 받거나 큐가 이상하면 꼭 RESULT_UNCONFIRMED 로 바꾼다.
    // 그래야 TransferExecution 이 "거절"로 적지 않고, 같은 requestNo 로 readPosting 해서 결과를 되찾는다.
    public String post(Long member, TransferCreateRequest request) {
        Optional<LedgerResult> answer;
        try {
            answer = queue.submit(UUID.randomUUID().toString(), QueueTypes.SEND_MONEY, member, // 큐 번호는 보낼 때마다 새로 (이전 시도의 늦은 답과 안 섞이게)
                    new AuthenticatedTransfer(request.getRequestNo(), request.getAccountId(),
                            request.getRequestType(), request.getAmount(), request.getToAccountNo(),
                            request.getToBank(), request.getDepositReference(), request.getAccountPassword()),
                    LedgerResult.class);                                     // 같은 거래인지는 서버2가 requestNo 로 알아봄
        } catch (QueueAnswerException error) {                               // 서버2가 확실히 거절함 (잔액 부족, 비밀번호 틀림 등)
            throw toError(error);                                            // 서버2 코드 → 서버1 에러 (모르는 코드는 RESULT_UNCONFIRMED)
        } catch (BusinessException error) {                                  // 스트림에 못 씀(LEDGER_DOWN)·답이 깨짐(LEDGER_BAD_ANSWER)
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED); // 돈이 나갔을 수도 있으니 "결과 확인 안 됨"
        }
        if (answer.isEmpty()) {                                              // 5초 안에 안 끝남 (서버2가 나중에 처리할 수 있음)
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        LedgerResult result = answer.get();                                  // 서버2가 기록한 거래
        // 서버2의 처리 결과가 방금 보낸 거래와 일치하는지 검사한다. expected는 비교용 표시 금액이다.
        boolean transfer = TransferEntity.TRANSFER.equals(request.getRequestType());
        String type = transfer ? "이체출금" : request.getRequestType();
        BigDecimal expected = request.getAmount();
        if (!TransferEntity.DEPOSIT.equals(type)) {
            expected = expected.negate();
        }
        if (result == null || result.getEntryId() == null || result.getEntryId() <= 0
                || result.getBalanceAfter() == null || result.getBalanceAfter().signum() < 0
                || result.getOccurredAt() == null || !request.getRequestNo().equals(result.getRequestNo())
                || !request.getAccountId().equals(result.getAccountId()) || !type.equals(result.getEntryType())
                || result.getAmount() == null || expected.compareTo(result.getAmount()) != 0
                || !validNumber(result.getTxNo())
                || (transfer && (!validNumber(result.getRecipientTxNo()) || result.getTxNo().equals(result.getRecipientTxNo())))
                || (!transfer && result.getRecipientTxNo() != null)) {
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        return result.getTxNo();
    }

    private boolean validNumber(String value) {
        return value != null && !value.isBlank() && value.length() <= 30;
    }

    public LedgerPosting readPosting(Long member, TransferCreateRequest request) {
        LedgerPosting result;
        try {
            result = queue.ask(QueueTypes.FIND_POSTING, member,
                    new PostingAsk(request.getAccountId(), request.getRequestNo()), LedgerPosting.class); // 요청번호로 기록된 거래 묻기
        } catch (QueueAnswerException | BusinessException error) {           // 실패 답·답 없음·깨진 답
            // 링크가 아직 없거나 서버가 응답하지 않아도 이전 거래의 실패를 확정할 수 없다.
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        boolean transfer = TransferEntity.TRANSFER.equals(request.getRequestType());
        String expectedType = transfer ? "이체출금" : request.getRequestType();
        if (result == null || !request.getRequestNo().equals(result.requestNo())
                || !Objects.equals(request.getDepositReference(), result.depositReference())
                || !validPostingEntry(result.primary()) || !request.getAccountId().equals(result.primary().account().accountId())
                || !member.equals(result.primary().account().memberId()) || !expectedType.equals(result.primary().entryType())
                || request.getAmount().compareTo(result.primary().amount()) != 0
                || !Objects.equals(request.getToAccountNo(), result.primary().counterpartyAccountNo())) {
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        LedgerPosting.Entry primary = result.primary();
        LedgerPosting.Entry recipient = result.recipient();
        if (transfer) {
            if (!validPostingEntry(recipient) || !"이체입금".equals(recipient.entryType())
                    || primary.entryId().equals(recipient.entryId()) || primary.txNo().equals(recipient.txNo())
                    || primary.account().accountId().equals(recipient.account().accountId())
                    || !request.getToAccountNo().equals(recipient.account().accountNo())
                    || !primary.account().accountNo().equals(recipient.counterpartyAccountNo())
                    || primary.amount().compareTo(recipient.amount()) != 0) {
                throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
            }
        } else if (recipient != null) {
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        return result;
    }

    private boolean validPostingEntry(LedgerPosting.Entry entry) {
        if (entry == null || entry.entryId() == null || entry.entryId() <= 0 || !validNumber(entry.txNo())
                || entry.amount() == null || entry.amount().signum() <= 0 || entry.amount().stripTrailingZeros().scale() > 0
                || entry.balanceAfter() == null || entry.balanceAfter().signum() < 0
                || entry.balanceAfter().stripTrailingZeros().scale() > 0 || entry.occurredAt() == null) {
            return false;
        }
        LedgerPosting.Account account = entry.account();
        return account != null && account.accountId() != null && account.accountId() > 0
                && account.memberId() != null && account.memberId() > 0 && account.createdAt() != null
                && account.accountNo() != null && !account.accountNo().isBlank() && account.accountNo().length() <= 20;
    }

    public external.transfer.dto.LedgerCopyBounds copyBounds() {
        var b = copyAsk(QueueTypes.COPY_RANGE, Map.of(), external.transfer.dto.LedgerCopyBounds.class); // 지금 계좌·거래 마지막 번호
        if (b == null || b.accountUpper() == null || b.entryUpper() == null || b.accountUpper() < 0 || b.entryUpper() < 0) copyInvalid();
        return b;
    }

    // 사본용으로 서버2에 묻는다. 서버끼리 하는 일이라 회원 번호는 null, 어떤 실패든 "결과 확인 안 됨"
    private <T> T copyAsk(String type, Object request, Class<T> answerType) {
        try {
            return queue.ask(type, null, request, answerType);              // 5초 안에 답 받기
        } catch (QueueAnswerException | BusinessException error) {           // 실패 답·답 없음·깨진 답
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
    }

    public List<LedgerPosting.Account> copyAccounts(long after, long upper, int size) {
        var rows = copyAsk(QueueTypes.COPY_ACCOUNTS, new CopyAsk(after, upper, size), LedgerPosting.Account[].class); // after 다음 계좌 size 줄
        if (rows == null || rows.length > size) copyInvalid();
        long previous = after;
        for (var a : rows) {
            if (!validCopyAccount(a) || a.accountId() <= previous || a.accountId() > upper) copyInvalid();
            previous = a.accountId();
        }
        return Arrays.asList(rows);
    }

    public List<LedgerPosting.Entry> copyEntries(long after, long upper, long accountUpper, int size) {
        var rows = copyAsk(QueueTypes.COPY_ENTRIES, new CopyAsk(after, upper, size), LedgerPosting.Entry[].class); // after 다음 거래 size 줄
        if (rows == null || rows.length > size) copyInvalid();
        long previous = after;
        for (var e : rows) {
            if (!validPostingEntry(e) || e.entryId() <= previous || e.entryId() > upper
                    || e.account().accountId() > accountUpper
                    || !validCopyType(e)) copyInvalid();
            previous = e.entryId();
        }
        return Arrays.asList(rows);
    }

    private boolean validCopyAccount(LedgerPosting.Account a) {
        return a != null && a.accountId() != null && a.accountId() > 0 && a.memberId() != null && a.memberId() > 0
                && a.accountNo() != null && !a.accountNo().isBlank() && a.accountNo().length() <= 20 && a.createdAt() != null;
    }

    private boolean validCopyType(LedgerPosting.Entry e) {
        boolean transfer = e.entryType() != null && e.entryType().startsWith("이체");
        return List.of("입금", "출금", "이체입금", "이체출금").contains(e.entryType() == null ? "" : e.entryType())
                && (transfer == (e.counterpartyAccountNo() != null))
                && (e.counterpartyAccountNo() == null || (!e.counterpartyAccountNo().isBlank() && e.counterpartyAccountNo().length() <= 20))
                && (e.memo() == null || e.memo().length() <= 50)
                && e.amount().precision() - e.amount().scale() <= 18
                && e.balanceAfter().precision() - e.balanceAfter().scale() <= 18;
    }

    private void copyInvalid() { throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED); }

    // 계좌 잔액 찾기: 서버2에 FIND_BALANCE 로 묻는다 (남의 계좌 404, 그 밖의 실패는 "결과 확인 안 됨")
    public LedgerResult balance(Long member, Long accountId) {
        LedgerResult row;
        try {
            row = queue.ask(QueueTypes.FIND_BALANCE, member, Map.of("accountId", accountId),
                    LedgerResult.class);                                     // 본문 {"accountId": 1}
        } catch (QueueAnswerException error) {                               // 서버2가 실패로 답함
            throw toError(error);                                            // 서버2 코드 → 서버1 에러
        } catch (BusinessException error) {                                  // 5초 안에 답 없음·답이 깨짐
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        requireAccount(accountId, row, true);                                // 물은 계좌의 답인지 검사 (빈 계좌 잔액 0 허용)
        return row;
    }

    // 계좌 거래 내역 찾기: 서버2에 FIND_HISTORY 로 묻는다 (before 보다 앞의 것을 size 줄까지)
    public List<LedgerResult> history(Long member, Long accountId, Long before, int size) {
        LedgerResult[] rows;
        try {
            rows = queue.ask(QueueTypes.FIND_HISTORY, member, new HistoryAsk(accountId, before, size),
                    LedgerResult[].class);                                   // 본문 {"accountId":1,"before":null,"size":20}
        } catch (QueueAnswerException error) {                               // 서버2가 실패로 답함
            throw toError(error);                                            // 서버2 코드 → 서버1 에러
        } catch (BusinessException error) {                                  // 5초 안에 답 없음·답이 깨짐
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        if (rows == null || rows.length > size) {                            // 달라는 것보다 많이 오면 이상한 답
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        for (LedgerResult row : rows) {
            requireAccount(accountId, row, false);                           // 줄마다 물은 계좌의 거래인지 검사
        }
        return Arrays.asList(rows);
    }

    private <T> T successfulBody(ResponseEntity<T> response) {
        if (response.getStatusCode().value() != 200) {
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        return response.getBody();
    }

    private void requireAccount(Long accountId, LedgerResult row, boolean allowEmptyBalance) {
        if (row == null || !accountId.equals(row.getAccountId()) || row.getBalanceAfter() == null
                || (!validNumber(row.getTxNo()) && !(allowEmptyBalance && isEmptyBalance(row)))) {
            throw new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
    }

    private boolean isEmptyBalance(LedgerResult row) {
        return row.getBalanceAfter().signum() == 0 && row.getTxNo() == null && row.getEntryId() == null
                && row.getRequestNo() == null && row.getRecipientTxNo() == null && row.getEntryType() == null
                && row.getAmount() == null && row.getOccurredAt() == null;
    }

    // HTTP 실패 응답 → 서버1 에러 (아직 HTTP로 부르는 메서드용, R10까지 쓰고 R12에서 지움)
    private BusinessException translate(RestClientResponseException error) {
        ErrorBody body;
        try {
            body = error.getResponseBodyAs(ErrorBody.class);
        } catch (RuntimeException unreadable) {
            return new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        if (body == null) {
            return new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        return toError(error.getStatusCode().value(), body.getCode());
    }

    // 큐 실패 답 → 서버1 에러 (toError = 에러로 바꾸기)
    private BusinessException toError(QueueAnswerException error) {
        return toError(error.getStatus(), error.getCode());          // 서버2가 준 상태 숫자와 코드 이름으로 비교
    }

    // 서버2의 상태 숫자 + 코드 이름을 서버1 이체 에러로 바꾼다. 모르는 답이면 "결과 확인 안 됨"
    private BusinessException toError(int status, String code) {
        if (code == null) {                                          // 코드가 없으면 무슨 실패인지 모름
            return new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED);
        }
        for (TransferErrorCode reason : List.of(TransferErrorCode.ACCOUNT_PASSWORD_REQUIRED,
                TransferErrorCode.ACCOUNT_PASSWORD_MISMATCH, TransferErrorCode.ACCOUNT_PASSWORD_LOCKED,
                TransferErrorCode.ACCOUNT_AUTH_BUSY, TransferErrorCode.ACCOUNT_AUTH_UNAVAILABLE)) {
            if (reason.name().equals(code) && reason.getStatus().value() == status) { // 계좌 비밀번호 관련은 이름·숫자 그대로
                return new BusinessException(reason);
            }
        }
        if (status == 404 && "NOT_FOUND".equals(code)) {                 // 계좌·거래 없음
            return new BusinessException(TransferErrorCode.RESOURCE_NOT_FOUND);
        }
        if (status == 400 && "INVALID_INPUT".equals(code)) {             // 서버2가 입력이 틀렸다고 함
            return new BusinessException(TransferErrorCode.LEDGER_INVALID_INPUT);
        }
        if (status == 403 && "DEPOSIT_NOT_APPROVED".equals(code)) {      // 입금 승인 확인 안 됨
            return new BusinessException(TransferErrorCode.DEPOSIT_NOT_APPROVED);
        }
        if (status == 409 && "REQUEST_CONFLICT".equals(code)) {          // 이미 쓴 요청번호
            return new BusinessException(TransferErrorCode.REQUEST_CONFLICT);
        }
        if (status == 409 && List.of("INSUFFICIENT_FUNDS", "INVALID_BALANCE", "WITHDRAWAL_RESTRICTED",
                "TRANSFER_RESTRICTED").contains(code)) {                 // 잔액 부족·제한 계좌는 같은 이름으로
            return new BusinessException(TransferErrorCode.valueOf(code));
        }
        return new BusinessException(TransferErrorCode.RESULT_UNCONFIRMED); // 그 밖의 답은 결과를 모름
    }

    @Getter
    @Setter
    public static class ErrorBody {
        private String code;
    }

    // 명시한 금융 원본과 일시 인증 입력만 큐 본문으로 전달한다. 다른 DTO/로그에는 재사용하지 않는다.
    private record AuthenticatedTransfer(String requestNo, Long accountId, String requestType,
            BigDecimal amount, String toAccountNo, String toBank, String depositReference, String accountPassword) {
        @Override public String toString() { return "AuthenticatedTransfer[redacted]"; }
    }
}
