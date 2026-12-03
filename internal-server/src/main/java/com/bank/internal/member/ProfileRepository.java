package com.bank.internal.member;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

interface ProfileRepository extends JpaRepository<ProfileEntity, Long> {
    // 이 연락처로 저장된 줄 중 가장 최근 것 (없으면 빈 Optional) , ByPhone -> WHERE phone = ?
    Optional<ProfileEntity> findFirstByPhoneOrderByProfileIdDesc(String phone);

    // 이 회원의 가장 최근 판 (version이 가장 큰 줄)
    Optional<ProfileEntity> findFirstByMemberOrderByVersionDesc(MemberEntity member);
}

/*
SELECT *                          -- ProfileEntity의 모든 칸
FROM profile
WHERE phone = '010-1111-1111'     -- ByPhone: 넘긴 값으로 찾기
ORDER BY profile_id DESC          -- OrderByProfileIdDesc: 최근 줄부터
LIMIT 1                           -- findFirst: 맨 위 하나만
*/
