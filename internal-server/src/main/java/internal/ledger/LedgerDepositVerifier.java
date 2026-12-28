package internal.ledger;

import java.math.BigDecimal;

// 권한 있는 승인 원본에서 참조번호, 회원, 계좌, 금액을 모두 대조한다.
// 검증을 통과하면 승인 원본의 원장 채널을 반환하고, 승인되지 않았으면 null을 반환한다.
public interface LedgerDepositVerifier {
    // 네 값이 같은 유효한 승인 원본을 찾아야 한다. 승인 참조의 중복 사용은 DB2에서 한 번 더 막는다.
    String findApprovedChannel(String depositReference, Long memberId, Long accountId, BigDecimal amount);

    // 서버2가 직접 만든 승인번호의 앞부분이다. 운영자가 발급한 승인번호(32자리)와 겹치지 않는다.
    String SERVER_ISSUED = "srv-";

    // 고객이 승인번호를 내지 않은 입금에 서버2가 승인 기록을 직접 만드는지 알려준다. 기본은 만들지 않는다.
    default boolean issuesReference() {
        return false;
    }

    // 이 입금 한 건에만 쓰는 승인 기록을 만들고 승인번호를 돌려준다. 만들 수 없으면 null이다.
    // 계좌 소유와 계좌 비밀번호를 확인한 뒤, 원장을 쓰는 트랜잭션 안에서만 부른다. 원장 기록이 취소되면 승인 기록도 취소된다.
    default String issueReference(Long memberId, Long accountId, BigDecimal amount) {
        return null;
    }
}
