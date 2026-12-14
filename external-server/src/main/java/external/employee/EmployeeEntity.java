package external.employee;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "employee")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmployeeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long employeeId;                                // 직원 번호 → employee_id

    @Column(nullable = false, unique = true)
    private String employeeNo;                              // 사번 (로그인 아이디) → employee_no

    @Column(nullable = false)
    private String name;                                    // 이름

    @Column(nullable = false)
    private String phone;                                   // 연락처 (인증번호 문자 보낼 곳)

    @Column(nullable = false)
    private String pwHash;                                  // 비밀번호 BCrypt 해시 → pw_hash
}