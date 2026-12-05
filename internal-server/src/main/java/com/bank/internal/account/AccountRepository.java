package com.bank.internal.account;

import com.bank.internal.member.MemberEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

interface AccountRepository extends JpaRepository<AccountEntity, Long> {   // account 패키지 안에서만 씀

    boolean existsByAccountNo(String accountNo);                 // 이 계좌번호가 이미 있으면 true

    Optional<AccountEntity> findFirstByMember(MemberEntity member);  // 이 회원의 계좌 1개 (없으면 빈 값)
}
