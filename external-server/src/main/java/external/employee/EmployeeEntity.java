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

    // 문자 보낸 번호를 화면에 보여 줄 때, 가운데를 가린 모양으로 돌려줌
    public String hidePhone() {
        String digits = phone.replaceAll("[^0-9]", "");          // 하이픈처럼 숫자가 아닌 글자는 빼기 (010-2190-4412 → 01021904412)
        String head = digits.substring(0, 3);                    // 앞 3자리 (010)
        String tail = digits.substring(digits.length() - 4);     // 끝 4자리 (4412)
        return head + "-****-" + tail;                           // 010-****-4412
    }
}

