package internal.account;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import internal.account.dto.AccountSummary;
import java.util.List;
import java.util.Optional;


interface AccountRepository extends JpaRepository<AccountEntity, Long> {   // account 패키지 안에서만 씀

    @Query("""
            SELECT new internal.account.dto.AccountSummary(a.accountId, a.accountNo)
            FROM AccountEntity a WHERE a.member.memberId = :memberId ORDER BY a.accountId
            """)
    @Transactional(readOnly = true)
    List<AccountSummary> findOwnedAccounts(@Param("memberId") Long memberId);

    boolean existsByAccountNo(String accountNo);                 // 이 계좌번호가 이미 있으면 true

    Optional<AccountEntity> findByRequestId(String requestId);   // 이 요청 번호로 만든 계좌 찾기 (없으면 빈 상자)
}
