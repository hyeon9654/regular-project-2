package com.bank.external.member;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MemberRepository extends JpaRepository<MemberEntity, Long> {
    boolean existsByPhone(String phone); // 이 번호로 가입한 회원이 있으면 true
}
