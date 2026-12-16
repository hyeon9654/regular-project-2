package external.idcard;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

// 본인 확인 결과 (DB1 identity 테이블)
interface IdentityRepository extends JpaRepository<IdentityEntity, Long> {

    // 신분증 사진 번호로 찾기 (없으면 빈 Optional)
    Optional<IdentityEntity> findByCardId(String cardId);

    // 이 회원의 기록 중 아직 계좌 ID가 비어 있는 가장 최근 것 (늦게 끝난 개설에 계좌 ID를 적으려고)
    Optional<IdentityEntity> findFirstByMemberIdAndAccountIdIsNullOrderByIdentityIdDesc(Long memberId);
}