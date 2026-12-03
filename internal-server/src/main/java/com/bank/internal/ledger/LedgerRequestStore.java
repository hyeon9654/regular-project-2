package com.bank.internal.ledger;

import lombok.AllArgsConstructor;
import lombok.Getter;

// 승인된 연결 테이블 또는 저장 계약에 맞춰 구현한다. 쓰기는 원장 INSERT와 같은 DB 트랜잭션에 참여해야 한다.
public interface LedgerRequestStore {
    Link findByRequestNo(String requestNo);

    boolean hasDepositReference(String depositReference);

    // 두 거래번호를 원장과 같은 트랜잭션에서 저장할 수 있는 구현만 이체를 허용한다.
    default boolean supportsPairedTransfers() {
        return false;
    }

    // DB2에서 requestNo와 null이 아닌 depositReference 각각의 유일성을 보장해야 한다.
    // INSERT 후 같은 트랜잭션에서 실패하면 링크와 원장 행이 함께 롤백되어야 한다.
    void insert(Link link);

    @Getter
    // 요청 한 건과 원장 행을 함께 찾는 값 객체다. 단순 입출금은 상대 계좌 필드가 비어 있다.
    @AllArgsConstructor
    class Link {
        private final String requestNo;
        private final Long memberId;
        private final Long accountId;
        private final String txNo;
        private final String depositReference;
        private final Long recipientAccountId;
        private final String recipientAccountNo;
        private final String recipientTxNo;
        private final String senderAccountNo;

        public Link(String requestNo, Long memberId, Long accountId, String txNo, String depositReference) {
            this(requestNo, memberId, accountId, txNo, depositReference, null, null, null, null);
        }
    }
}
