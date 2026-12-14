package external.employee;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface EmployeeRepository extends JpaRepository<EmployeeEntity, Long> {

    Optional<EmployeeEntity> findByEmployeeNo(String employeeNo);   // 사번으로 직원 한 명 찾기 (없으면 빈 Optional)
}