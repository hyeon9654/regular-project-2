package external.employee;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.Optional;

public interface RoleRepository extends JpaRepository<RoleEntity, Long> {

    // 이 직원의 지금 직급 한 줄 (이미 시작된 줄 중 가장 최근 것, 없으면 빈 Optional)
    @Query("""
            select r from RoleEntity r
            where r.employee.employeeId = :employeeId
              and r.validFrom <= :now
            order by r.validFrom desc, r.version desc
            limit 1
            """)                                                    // @Query: 메서드 이름 대신 직접 쓴 JPQL로 찾기
    Optional<RoleEntity> findNowRole(Long employeeId,                // 직원 번호 → :employeeId
                                     LocalDateTime now);             // 지금 시각 → :now
}