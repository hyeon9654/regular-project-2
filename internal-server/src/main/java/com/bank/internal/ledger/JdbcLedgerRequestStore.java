package com.bank.internal.ledger;

import org.springframework.jdbc.core.JdbcTemplate;
import java.util.List;

// 원장과 같은 DataSource 트랜잭션에 참여한다. 테이블과 권한이 준비된 환경에서 등록한다.
public class JdbcLedgerRequestStore implements LedgerRequestStore {
    private final JdbcTemplate jdbc;

    public JdbcLedgerRequestStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Link findByRequestNo(String requestNo) {
        List<Link> links = jdbc.query("""
                SELECT member_id, account_id, tx_no, deposit_reference,
                       recipient_account_id, recipient_account_no, recipient_tx_no, sender_account_no
                FROM ledger_request_link WHERE request_no = ?
                """, (row, index) -> new Link(requestNo, row.getLong("member_id"), row.getLong("account_id"),
                row.getString("tx_no"), row.getString("deposit_reference"),
                row.getObject("recipient_account_id", Long.class), row.getString("recipient_account_no"),
                row.getString("recipient_tx_no"), row.getString("sender_account_no")), requestNo);
        return links.isEmpty() ? null : links.get(0);
    }

    @Override
    public boolean hasDepositReference(String depositReference) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM ledger_request_link WHERE deposit_reference = ?)
                """, Boolean.class, depositReference));
    }

    @Override
    public boolean supportsPairedTransfers() {
        return true;
    }

    // 이체라면 송신·수신 거래번호 모두 같은 요청번호에 묶는다. UNIQUE 충돌도 원장과 함께 롤백된다.
    @Override
    public void insert(Link link) {
        jdbc.update("""
                INSERT INTO ledger_request_link(request_no, member_id, account_id, tx_no, deposit_reference,
                                                recipient_account_id, recipient_account_no, recipient_tx_no, sender_account_no)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, link.getRequestNo(), link.getMemberId(), link.getAccountId(), link.getTxNo(),
                link.getDepositReference(), link.getRecipientAccountId(), link.getRecipientAccountNo(),
                link.getRecipientTxNo(), link.getSenderAccountNo());
    }
}
