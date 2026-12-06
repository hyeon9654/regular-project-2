package com.bank.external.transfer;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

// JpaRepository의 두 타입은 매핑할 엔티티와 기본 키 타입이다. 여기서는 TransferEntity와 Long이다.
// nativeQuery=true는 실제 테이블과 컬럼 이름을 쓰는 SQL이다. @Param이 메서드 인자를 SQL의 :이름에 연결한다.
public interface TransferRepository extends JpaRepository<TransferEntity, Long> {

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
}
