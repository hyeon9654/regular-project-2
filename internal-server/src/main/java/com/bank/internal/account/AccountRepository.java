package com.bank.internal.account;
import org.springframework.data.jpa.repository.JpaRepository;


interface AccountRepository extends JpaRepository<AccountEntity, Long> {   // account 패키지 안에서만 씀

    boolean existsByAccountNo(String accountNo);                 // 이 계좌번호가 이미 있으면 true
}
