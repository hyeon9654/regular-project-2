package com.bank.external.transfer;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface TransferRepository extends JpaRepository<TransferEntity, Long> {

    // 수업 day07 TodoRepository의 nativeQuery 방식. DB2 account 사본만 조회한다.
    // AccountEntity를 대신 생성하지 않고 PDF 4쪽의 account_id/member_id를 사용한다.
    @Query(value = "SELECT COUNT(*) FROM account "
            + "WHERE account_id = :accountId AND member_id = :memberId", nativeQuery = true)
    long countOwnedAccount(@Param("accountId") Long accountId, @Param("memberId") Long memberId);

    // 요청번호만으로 조회하지 않는다. SQL에서 회원 소유권과 입출금 유형을 함께 제한한다.
    @Query(value = "SELECT t.* FROM transfer t JOIN account a ON a.account_id = t.account_id "
            + "WHERE t.request_no = :requestNo AND a.member_id = :memberId "
            + "AND t.request_type IN ('입금', '출금')", nativeQuery = true)
    TransferEntity findOwnedRequest(@Param("requestNo") String requestNo, @Param("memberId") Long memberId);

    // 모든 행을 가져온 뒤 Java에서 거르지 않고, DB 조회 단계에서 소유권과 최대 개수를 제한한다.
    @Query(value = "SELECT t.* FROM transfer t JOIN account a ON a.account_id = t.account_id "
            + "WHERE t.account_id = :accountId AND a.member_id = :memberId "
            + "AND t.request_type IN ('입금', '출금') "
            + "ORDER BY t.created_at DESC, t.request_id DESC LIMIT :limit OFFSET :offset", nativeQuery = true)
    List<TransferEntity> findOwnedRequests(@Param("accountId") Long accountId,
                                          @Param("memberId") Long memberId,
                                          @Param("limit") int limit, @Param("offset") long offset);
}
