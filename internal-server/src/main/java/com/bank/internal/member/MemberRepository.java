package com.bank.internal.member;

import org.springframework.data.jpa.repository.JpaRepository;


public interface MemberRepository extends JpaRepository<MemberEntity, Long> {

    boolean existsByMemberNo(String memberNo);   // 이 회원 코드가 이미 있으면 true
}
