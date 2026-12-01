package com.bank.internal.ledger;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class LedgerRepository {
    @PersistenceContext
    private EntityManager entityManager;

    boolean ownsAccount(Long accountId, Long memberId) {
        Number count = (Number) entityManager.createNativeQuery("""
                SELECT COUNT(*) FROM account WHERE account_id = :accountId AND member_id = :memberId
                """).setParameter("accountId", accountId).setParameter("memberId", memberId).getSingleResult();
        return count.longValue() > 0;
    }

    boolean isWithdrawalRestricted(Long accountId) {
        return isDebitRestricted(accountId, "출금");
    }

    boolean isTransferRestricted(Long accountId) {
        return isDebitRestricted(accountId, "이체");
    }

    private boolean isDebitRestricted(Long accountId, String operation) {
        // 이체로 돈이 나갈 때는 출금 동결과 이체 동결을 모두 확인한다.
        // 동결은 같은 계좌·범위의 해제가 해당 기록을 직접 가리켜야 풀린다.
        Number count = (Number) entityManager.createNativeQuery("""
                SELECT COUNT(*) FROM restriction r
                WHERE r.account_id = :accountId AND (
                    r.scope IS NULL OR r.scope NOT IN ('출금', '이체')
                    OR r.action IS NULL OR r.action NOT IN ('동결', '해제')
                    OR (r.scope IN ('출금', :operation) AND r.action = '동결' AND NOT EXISTS (
                        SELECT 1 FROM restriction x
                        WHERE x.account_id = r.account_id AND x.scope = r.scope
                          AND x.action = '해제' AND x.releases_id = r.restriction_id
                          AND x.restriction_id > r.restriction_id
                    ))
                )
                """).setParameter("accountId", accountId).setParameter("operation", operation).getSingleResult();
        return count.longValue() > 0;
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
