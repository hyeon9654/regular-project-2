package internal.ledger;

import internal.ledger.dto.LedgerPosting;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Tuple;
import jakarta.persistence.TypedQuery;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public class LedgerRepository {
    List<?> recipientRows(String accountNo) {
        return entityManager.createNativeQuery("SELECT a.account_no,m.name FROM account a JOIN member m ON m.member_id=a.member_id WHERE a.account_no=:no")
                .setParameter("no", accountNo).getResultList();
    }

    List<?> recentRecipientRows(Long member) {
        return entityManager.createNativeQuery("""
                SELECT target.account_no,m.name FROM (
                    SELECT l.counterparty_account_no AS account_no, MAX(l.entry_id) AS last_id
                    FROM ledger l JOIN account own ON own.account_id=l.account_id
                    WHERE own.member_id=:member AND l.entry_type='이체출금'
                    GROUP BY l.counterparty_account_no
                ) recent JOIN account target ON target.account_no=recent.account_no
                JOIN member m ON m.member_id=target.member_id
                ORDER BY recent.last_id DESC LIMIT 10
                """).setParameter("member",member).getResultList();
    }
    @PersistenceContext
    private EntityManager entityManager;

    // 계좌와 회원이 같은 행에 있어야 본인 계좌다. 서버1이 보낸 계좌번호만으로 허용하지 않는다.
    boolean ownsAccount(Long accountId, Long memberId) {
        Number count = (Number) entityManager.createNativeQuery("""
                SELECT COUNT(*) FROM account WHERE account_id = :accountId AND member_id = :memberId
                """).setParameter("accountId", accountId).setParameter("memberId", memberId).getSingleResult();
        return count.longValue() > 0;
    }

    boolean hasUnreleasedFreeze(Long accountId) {
        Number count = (Number) entityManager.createNativeQuery("""
                SELECT COUNT(*) FROM restriction f
                WHERE f.account_id = :accountId AND f.action = '동결'
                  AND NOT EXISTS (
                    SELECT 1 FROM restriction r
                    WHERE r.releases_id = f.restriction_id AND r.action = '해제'
                      AND r.account_id = f.account_id AND r.restriction_id > f.restriction_id
                      AND r.created_at >= f.created_at
                  )
                """).setParameter("accountId", accountId).getSingleResult();
        return count.longValue() > 0;
    }

    String findAccountNumber(Long accountId) {
        return (String) entityManager.createNativeQuery("SELECT account_no FROM account WHERE account_id = :id")
                .setParameter("id", accountId).getSingleResult();
    }

    // 사본에 필요한 네 컬럼만 조회한다. 비밀번호 해시는 조회 대상에 넣지 않는다.
    LedgerPosting.Account findAccountCopy(Long accountId) {
        List<Tuple> rows = entityManager.createQuery("""
                SELECT a.accountNo AS accountNo, a.member.memberId AS memberId, a.createdAt AS createdAt
                FROM AccountEntity a WHERE a.accountId = :id
                """, Tuple.class).setParameter("id", accountId).getResultList();
        if (rows.isEmpty()) {
            throw new LedgerException(LedgerErrorCode.LEDGER_NOT_READY);
        }
        Tuple row = rows.get(0);
        return new LedgerPosting.Account(accountId, row.get("accountNo", String.class),
                row.get("memberId", Long.class), row.get("createdAt", LocalDateTime.class));
    }

    Long findAccountIdByNumber(String accountNo) {
        // 받는 계좌는 Fink 계좌의 존재만 확인하므로 회원 ID 조건을 붙이지 않는다.
        List<?> rows = entityManager.createNativeQuery("""
                SELECT account_id FROM account WHERE account_no = :accountNo
                """).setParameter("accountNo", accountNo).getResultList();
        if (rows.size() != 1) {
            return null;
        }
        Number accountId = (Number) rows.get(0);
        return accountId.longValue();
    }

    LedgerEntry findLatest(Long accountId) {
        List<LedgerEntry> rows = findHistory(accountId, null, 1);
        if (rows.isEmpty()) {
            return null;
        }
        return rows.get(0);
    }

    List<LedgerEntry> findHistory(Long accountId, Long beforeEntryId, int size) {
        // 다음 페이지는 직전 페이지의 마지막 거래 ID보다 작은 행부터 읽는다.
        String query = "SELECT e FROM LedgerEntry e WHERE e.accountId = :accountId";
        if (beforeEntryId != null) {
            query += " AND e.entryId < :beforeEntryId";
        }
        TypedQuery<LedgerEntry> entries = entityManager.createQuery(query + " ORDER BY e.entryId DESC", LedgerEntry.class)
                .setParameter("accountId", accountId).setMaxResults(size);
        if (beforeEntryId != null) {
            entries.setParameter("beforeEntryId", beforeEntryId);
        }
        return entries.getResultList();
    }

    LedgerEntry findEntry(String txNo, Long accountId) {
        List<LedgerEntry> rows = entityManager.createQuery("""
                SELECT e FROM LedgerEntry e WHERE e.txNo = :txNo AND e.accountId = :accountId
                """, LedgerEntry.class).setParameter("txNo", txNo)
                .setParameter("accountId", accountId).getResultList();
        if (rows.isEmpty()) {
            return null;
        }
        return rows.get(0);
    }

    void insert(LedgerEntry entry) {
        // persist는 새 행을 추가한다. 이 Repository는 원장 수정·삭제 메서드를 제공하지 않는다.
        entityManager.persist(entry);
    }
}
