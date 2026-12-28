package external.credit;

import external.common.log.RequestInfo;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;

/** 여신 요청이 거절됐을 때 고객 앱과 직원 웹에 보여 줄 한국어 안내를 한곳에 모은다. */
final class CreditFailureMessages {

    // 1. 여신 서비스가 보낸 거절 이유 가운데 화면까지 전달해도 되는 것
    //    여기에 없는 이유는 전달하지 않는다 ( SQL 이나 외부 서비스 원문이 섞이지 않게 한다 )
    private static final Map<String, String> UPSTREAM = Map.ofEntries(
            Map.entry( "INVALID_INPUT", "입력한 내용을 확인해 주세요." ),
            Map.entry( "FUNDING_CAPACITY_EXCEEDED", "요청 금액이 지금 이용할 수 있는 한도를 넘었습니다. 가용 한도를 확인해 주세요." ),
            Map.entry( "EXCEEDS_DEBT", "상환 금액이 갚을 금액보다 많습니다. 이용 원금과 미납 이자를 확인해 주세요." ),
            Map.entry( "DRAWDOWN_RESTRICTED", "지금은 인출할 수 없습니다. 계약 기간과 미납 이자, 종료 요청 여부를 확인해 주세요." ),
            Map.entry( "CONTRACT_NOT_ACTIVE", "이용 중인 계약이 아니어서 처리할 수 없습니다." ),
            Map.entry( "PLATFORM_RESTRICTED", "이상거래 확인이나 계좌 이용 제한이 있어 처리할 수 없습니다. 제한이 풀린 뒤 이용해 주세요." ),
            Map.entry( "ELIGIBILITY_EXPIRED", "이용 자격을 확인한 시간이 지났습니다. 다시 요청해 주세요." ),
            Map.entry( "PAYMENT_PENDING", "먼저 요청한 거래를 처리하고 있습니다. 그 결과를 확인한 뒤 다시 요청해 주세요." ),
            Map.entry( "IDEMPOTENCY_CONFLICT", "같은 요청이 다른 내용으로 이미 접수됐습니다. 기존 거래 결과를 확인해 주세요." ),
            Map.entry( "DELINQUENT", "납부일이 지난 이자가 있어 처리할 수 없습니다. 미납 이자를 먼저 납부해 주세요." ),
            Map.entry( "CLOSURE_OBLIGATIONS", "이용 원금이나 이자, 처리 중인 거래 또는 연장 신청이 남아 있어 계약을 종료할 수 없습니다. 모두 정리한 뒤 다시 요청해 주세요." ),
            Map.entry( "EXTENSION_NOT_ELIGIBLE", "지금은 만기를 연장할 수 없는 계약입니다. 만기일과 종료 요청 여부를 확인해 주세요." ),
            Map.entry( "EXTENSION_STATE_CONFLICT", "이미 진행 중이거나 처리가 끝난 연장 신청입니다. 진행 상태를 다시 조회해 주세요." ),
            Map.entry( "MANDATE_REQUIRED", "이용할 수 있는 자동 출금 약정이 없습니다. 약정을 먼저 등록해 주세요." ),
            Map.entry( "TERMS_CHANGED", "승인 조건이나 진행 상태가 바뀌었습니다. 내용을 다시 조회한 뒤 진행해 주세요." ),
            Map.entry( "CONSENT_REQUIRED", "약정 내용에 동의해야 진행할 수 있습니다." ),
            Map.entry( "OTP_REQUIRED", "문자 인증이 필요합니다. 인증번호를 다시 요청해 주세요." ),
            Map.entry( "OTP_INVALID", "인증번호가 일치하지 않습니다. 다시 확인해 주세요." ),
            Map.entry( "OTP_EXPIRED", "인증번호 유효시간이 지났습니다. 인증번호를 다시 요청해 주세요." ),
            Map.entry( "OTP_LOCKED", "인증번호를 여러 번 잘못 입력했습니다. 인증번호를 다시 요청해 주세요." ),
            Map.entry( "OTP_USED", "이미 사용한 인증번호입니다. 인증번호를 다시 요청해 주세요." ),
            Map.entry( "OTP_RESEND_LIMIT", "인증번호는 30초 뒤에 다시 요청할 수 있습니다." ),
            Map.entry( "OTP_DELIVERY_UNCONFIRMED", "인증 문자가 보내졌는지 확인하지 못했습니다. 30초 뒤에 다시 요청해 주세요." ),
            Map.entry( "CONTACT_CHANGED", "인증 도중 연락처가 바뀌었습니다. 인증번호를 다시 요청해 주세요." ),
            Map.entry( "OPEN_APPLICATION_EXISTS", "이미 진행 중인 대출 신청이 있습니다. 신청 결과를 먼저 확인해 주세요." ),
            Map.entry( "ACTIVE_CONTRACT_EXISTS", "이미 이용 중인 마이너스통장 계약이 있습니다." ),
            Map.entry( "APPLICATION_STATE_CONFLICT", "이미 처리됐거나 상태가 바뀐 신청입니다. 목록을 다시 조회해 주세요." ),
            Map.entry( "PRIORITY_DEBT_PRESENT", "먼저 납부해야 할 이자가 있습니다. 미납 이자를 확인해 주세요." )
    );

    // 2. 서버1 과 은행 원장에서 정한 거절 이유
    private static final Map<String, String> LOCAL = Map.ofEntries(
            Map.entry( "ACCOUNT_PASSWORD_REQUIRED", "계좌 비밀번호를 입력해 주세요." ),
            Map.entry( "ACCOUNT_PASSWORD_MISMATCH", "계좌 비밀번호가 일치하지 않습니다. 반복 오류 시 계좌 인증이 잠길 수 있습니다." ),
            Map.entry( "ACCOUNT_PASSWORD_LOCKED", "계좌 비밀번호 인증이 잠겨 있습니다. 잠금 정책에 따른 해제 후 이용해 주세요." ),
            Map.entry( "INSUFFICIENT_FUNDS", "연결 계좌의 잔액이 부족합니다." ),
            Map.entry( "WITHDRAWAL_RESTRICTED", "연결 계좌의 출금이 제한돼 있습니다. 계좌 상태를 확인해 주세요." ),
            Map.entry( "REQUEST_CONFLICT", "이미 접수된 요청과 내용이 달라 처리하지 않았습니다. 기존 거래 결과를 확인해 주세요." ),
            Map.entry( "CREDIT_BANK_UNCONFIRMED", "은행 인증 또는 거래 결과를 확인하지 못했습니다. 기존 거래 결과를 확인해 주세요." ),
            Map.entry( "CREDIT_COPY_UNCONFIRMED", "은행 거래의 원장 사본 반영을 확인하지 못했습니다. 새 거래를 만들지 말고 기존 거래 결과를 다시 조회해 주세요." ),
            Map.entry( "CREDIT_SMS_DISABLED", "지금은 인증 문자를 보낼 수 없습니다. 잠시 뒤 다시 시도해 주세요." ),
            Map.entry( "CREDIT_SMS_UNCONFIRMED", "인증 문자가 보내졌는지 확인하지 못했습니다. 잠시 뒤 다시 시도해 주세요." ),
            Map.entry( "ACCOUNT_NOT_FOUND", "선택한 계좌를 찾을 수 없습니다. 연결 계좌를 다시 선택해 주세요." ),
            Map.entry( "CREDIT_PLATFORM_UNAVAILABLE", "지금은 고객과 계좌 상태를 확인할 수 없어 처리하지 않았습니다. 잠시 뒤 다시 시도해 주세요." ),
            Map.entry( "UNAUTHORIZED", "로그인이 필요합니다. 다시 로그인해 주세요." ),
            Map.entry( "FORBIDDEN", "이 업무를 처리할 권한이 없습니다. 로그인한 계정을 확인해 주세요." ),
            Map.entry( "NOT_FOUND", "요청한 내용을 찾을 수 없습니다." )
    );

    private static final String DEFAULT = "여신 요청을 처리하지 못했습니다. 현재 처리 상태를 확인해 주세요. 금융 거래는 새 요청을 만들지 말고 기존 거래 결과를 확인해 주세요.";

    // 3. 여신 서비스의 확정된 거절( 400 , 409 , 422 )과 문자 발송 실패만 이유를 전달한다
    //    권한( 403 ) , 없는 자료( 404 ) , 통신 장애( 503 )는 정해 둔 코드만 전달하고 나머지는 하나로 묶는다
    private static final Set<Integer> REFUSED = Set.of( 400, 409, 422 );

    static boolean canRelay( int status, String code ) {
        if( code == null ){ return false; }
        if( status == 503 ){ return code.equals( "OTP_DELIVERY_UNCONFIRMED" ) || UNAVAILABLE.containsKey( code ); }
        if( status == 403 ){ return code.equals( "FORBIDDEN" ); }
        if( status == 404 ){ return MISSING.contains( code ); }
        return UPSTREAM.containsKey( code ) && REFUSED.contains( status );
    }

    // 3-1. 없는 자료와 통신 장애 : 확정된 거절이 아니므로 503 은 그대로 503 이다
    private static final Set<String> MISSING = Set.of( "NOT_FOUND", "APPLICATION_NOT_FOUND", "CONTRACT_NOT_FOUND" );
    private static final Map<String, String> UNAVAILABLE = Map.of(
            "PLATFORM_STATE_UNKNOWN", "고객과 계좌의 이용 제한 상태를 확인하지 못해 처리하지 않았습니다. 잠시 뒤 다시 시도해 주세요.",
            "PLATFORM_BACKCHANNEL_UNAVAILABLE", "은행 서버와 연결하지 못해 처리하지 않았습니다. 잠시 뒤 다시 시도해 주세요.",
            "FUNDING_UNCONFIRMED", "금융 거래의 결과를 아직 확인하지 못했습니다. 새 요청을 만들지 말고 기존 거래 결과를 확인해 주세요."
    );

    // 4. 이유에 맞는 안내를 돌려준다
    static String message( String code ) {
        if( code == null ){ return DEFAULT; }
        if( UPSTREAM.containsKey( code ) ){ return UPSTREAM.get( code ); }
        if( UNAVAILABLE.containsKey( code ) ){ return UNAVAILABLE.get( code ); }
        if( MISSING.contains( code ) ){ return LOCAL.get( "NOT_FOUND" ); }
        return LOCAL.getOrDefault( code, DEFAULT );
    }

    // 5. 이용 제한 거절 : 서버1 이 확인한 사실만 말한다 ( 확인한 것이 없으면 null , 기본 안내가 나온다 )
    static String restriction( CreditPlatformSnapshotService.Snapshot used, boolean customer ) {
        if( used == null ){ return null; }
        List<String> reasons = new ArrayList<>();
        if( "RESTRICTED".equals( used.explanation() ) ){ reasons.add( "확인이 끝나지 않은 이상거래가" ); }
        else if( "RESTRICTED".equals( used.fds() ) ){ reasons.add( "결과가 확정되지 않은 입금·출금·이체 요청이" ); }
        if( used.accounts() != null && used.accounts().stream().anyMatch( account -> "RESTRICTED".equals( account.frozen() ) ) ){ reasons.add( "동결된 계좌가" ); }
        if( reasons.isEmpty() ){ return null; }
        String found = String.join( " 있고 ", reasons );
        if( !customer ){ return "신청 고객에게 " + found + " 있어 승인할 수 없습니다. 먼저 정리됐는지 확인해 주세요."; }
        return found + " 있어 지금은 처리할 수 없습니다. "
                + ( "RESTRICTED".equals( used.explanation() ) ? "이상거래 확인이 끝난 뒤 다시 이용해 주세요." : "거래 내역에서 처리 상태를 확인한 뒤 다시 이용해 주세요." );
    }

    // 6. 화면에 보낼 오류 응답 : 이유 코드와 상태는 그대로 두고 , 원인을 확정하지 못한 오류에는 추적번호를 붙인다
    static ResponseEntity<Map<String, String>> response( CreditIdentityClient.Failure failure ) {
        String message = failure.detail == null ? message( failure.code ) : failure.detail;
        String trace = RequestInfo.shortTrace();
        if( !trace.isEmpty() && ( failure.status >= 500 || message.equals( DEFAULT ) ) ){ message += " (추적번호 " + trace + ")"; }
        LOG.info( "credit_response status={} code={} requestId={}", failure.status, failure.code, RequestInfo.getRequestId() );
        Map<String, String> body = new LinkedHashMap<>();
        body.put( "code", failure.code );
        body.put( "message", message );
        if( !trace.isEmpty() ){ body.put( "traceId", RequestInfo.getRequestId() ); }
        return ResponseEntity.status( failure.status ).body( body );
    }

    private static final Logger LOG = LoggerFactory.getLogger( CreditFailureMessages.class );

    private CreditFailureMessages() { }
}
