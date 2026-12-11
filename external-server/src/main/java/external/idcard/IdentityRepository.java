package external.idcard;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

// 본인 확인 결과 (DB1 identity 테이블)
interface IdentityRepository extends JpaRepository<IdentityEntity, Long> {

    // 신분증 사진 번호로 찾기 (없으면 빈 Optional)
    Optional<IdentityEntity> findByCardId(String cardId);
}