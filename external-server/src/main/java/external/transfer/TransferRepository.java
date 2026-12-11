package external.transfer;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

// JpaRepository의 두 타입은 매핑할 엔티티와 기본 키 타입이다. 여기서는 TransferEntity와 Long이다.
// nativeQuery=true는 실제 테이블과 컬럼 이름을 쓰는 SQL이다. @Param이 메서드 인자를 SQL의 :이름에 연결한다.
public interface TransferRepository extends JpaRepository<TransferEntity, Long> {

    // 계좌 소유권과 최신 사본을 한 SQL 스냅샷에서 읽는다. 원장이 없어도 계좌 행은 남긴다.
    @Query(value = """
            SELECT a.account_id AS "accountId", l.entry_id AS "entryId",
                   l.balance_after AS "balanceAfter", l.tx_no AS "txNo",
                   l.occurred_at AS "occurredAt", l.created_at AS "copiedAt"
            FROM account a LEFT JOIN LATERAL (
                SELECT entry_id, balance_after, tx_no, occurred_at, created_at
                FROM ledger WHERE account_id = a.account_id ORDER BY entry_id DESC LIMIT 1
            ) l ON true
            WHERE a.account_id = :accountId AND a.member_id = :memberId
            """, nativeQuery = true)
    BalanceCopyRow findOwnedBalanceCopy(@Param("accountId") Long accountId, @Param("memberId") Long memberId);

    interface BalanceCopyRow {
        Long getAccountId();
        Long getEntryId();
        BigDecimal getBalanceAfter();
        String getTxNo();
        LocalDateTime getOccurredAt();
        LocalDateTime getCopiedAt();
    }

    // PostgreSQL에서 현재 연결로 두 소유권 컬럼을 모두 읽을 수 있는지 확인한다.
    // to_regclass는 테이블이 없으면 NULL이므로 업무 데이터를 읽기 전에 준비 상태를 판단할 수 있다.
    @Query(value = """
            SELECT COUNT(*) < 2 FROM pg_attribute
            WHERE attrelid = to_regclass('account') AND attname IN ('account_id', 'member_id')
              AND NOT attisdropped AND has_column_privilege(attrelid, attnum, 'SELECT')
            """, nativeQuery = true)
    boolean missingAccountProjection();

    // DB1에 계좌 사본이 제공되는 환경의 요청 이력용 조회다. 원장 거래는 서버2가 다시 검증한다.
    // AccountEntity를 대신 생성하지 않고 PDF 4쪽의 account_id/member_id를 사용한다.
    // 계좌 ID와 회원 ID가 모두 일치하는 행을 센다. 0이면 이 고객이 조회할 수 있는 계좌가 없다.
    @Query(value = "SELECT COUNT(*) FROM account "
            + "WHERE account_id = :accountId AND member_id = :memberId", nativeQuery = true)
    long countOwnedAccount(@Param("accountId") Long accountId, @Param("memberId") Long memberId);

    // 요청번호와 함께 보내는 계좌 소유권 및 지원하는 거래 유형을 확인한다.
    // JOIN으로 계좌의 회원 ID를 확인하고, SELECT t.*로 요청 테이블의 컬럼을 엔티티에 매핑한다.
    @Query(value = "SELECT t.* FROM transfer t JOIN account a ON a.account_id = t.account_id "
            + "WHERE t.request_no = :requestNo AND a.member_id = :memberId "
            + "AND t.request_type IN ('입금', '출금', '이체')", nativeQuery = true)
    TransferEntity findOwnedRequest(@Param("requestNo") String requestNo, @Param("memberId") Long memberId);

    // 모든 행을 가져온 뒤 Java에서 거르지 않고, DB 조회 단계에서 소유권과 최대 개수를 제한한다.
    // 최신 요청부터 정렬하고, 생성 시각이 같으면 기본 키가 큰 요청을 앞에 둔다.
    // OFFSET만큼 건너뛴 뒤 LIMIT만큼 가져온다. 건너뛴 뒤 남은 행이 적으면 그만큼만 반환한다.
    @Query(value = "SELECT t.* FROM transfer t JOIN account a ON a.account_id = t.account_id "
            + "WHERE t.account_id = :accountId AND a.member_id = :memberId "
            + "AND t.request_type IN ('입금', '출금', '이체') "
            + "ORDER BY t.created_at DESC, t.request_id DESC LIMIT :limit OFFSET :offset", nativeQuery = true)
    List<TransferEntity> findOwnedRequests(@Param("accountId") Long accountId,
                                          @Param("memberId") Long memberId,
                                          @Param("limit") int limit, @Param("offset") long offset);

    // 완료는 원장 행이 기준이다. 계좌와 거래번호가 모두 맞는 공식 연결에서만 요청번호를 읽는다.
    String POSTED_HISTORY = """
            SELECT l.entry_id AS "entryId", t.request_id AS "requestId", a.account_no AS "accountNo",
                   l.entry_type AS type, l.memo AS memo, l.counterparty_account_no AS "otherNo",
                   l.amount AS amount, l.balance_after AS "balanceAfter", '완료' AS status,
                   l.tx_no AS "txNo", t.request_no AS "requestNo", l.occurred_at AS at,
                   t.processed_at AS "processedAt"
            FROM ledger l JOIN account a ON a.account_id = l.account_id
            LEFT JOIN transfer t ON t.result_tx_no = l.tx_no AND t.account_id = l.account_id AND t.status = '완료'
            WHERE a.account_id = :accountId AND a.member_id = :memberId
            """;

    // 아직 원장과 연결되지 않은 요청은 처리중·거절만 포함한다. 페이지는 두 결과를 합친 뒤 자른다.
    @Query(value = "SELECT h.* FROM (" + POSTED_HISTORY + """
            UNION ALL
            SELECT NULL, t.request_id, a.account_no,
                   CASE WHEN t.request_type = '이체' THEN '이체출금' ELSE t.request_type END,
                   NULL, t.to_account_no, t.amount, NULL, t.status, NULL, t.request_no,
                   t.created_at, t.processed_at
            FROM transfer t JOIN account a ON a.account_id = t.account_id
            WHERE a.account_id = :accountId AND a.member_id = :memberId AND t.status IN ('처리중', '거절')
            ) h
            WHERE (:type = '전체' OR h.type = :type)
            ORDER BY h.at DESC, h."entryId" DESC NULLS LAST, h."requestId" DESC NULLS LAST
            LIMIT :limit OFFSET :offset
            """, nativeQuery = true)
    List<HistoryRow> findHistory(@Param("accountId") Long accountId, @Param("memberId") Long memberId,
                                 @Param("type") String type, @Param("limit") int limit, @Param("offset") long offset);

    @Query(value = POSTED_HISTORY + "AND l.tx_no = :txNo", nativeQuery = true)
    HistoryRow findHistoryEntry(@Param("accountId") Long accountId, @Param("memberId") Long memberId,
                                @Param("txNo") String txNo);

    // SQL 별칭과 같은 이름을 사용한다. 읽기 결과에는 JPA Entity의 변경 추적이 필요 없다.
    interface HistoryRow {
        Long getEntryId();
        Long getRequestId();
        String getAccountNo();
        String getType();
        String getMemo();
        String getOtherNo();
        BigDecimal getAmount();
        BigDecimal getBalanceAfter();
        String getStatus();
        String getTxNo();
        String getRequestNo();
        LocalDateTime getAt();
        LocalDateTime getProcessedAt();
    }
}
