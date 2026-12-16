package external.employee;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "role")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RoleEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long roleId;                                    // 직급 줄 번호 → role_id

    @ManyToOne(fetch = FetchType.LAZY)                      // 직급 여러 줄 → 직원 한 명 (다대일), 직원 정보는 쓸 때만 읽음
    @JoinColumn(name = "employee_id", nullable = false)     // role 표의 employee_id 칸으로 employee 표와 이어짐
    private EmployeeEntity employee;                        // 이 직급의 주인 직원

    @Column(nullable = false)
    private Integer version;                                // 판 번호 (클수록 나중 판)

    @Column(nullable = false)
    private String role;                                    // 직급: "사원" 또는 "팀장"

    @Column(nullable = false)
    private LocalDateTime validFrom;                        // 이 직급이 시작된 때 → valid_from

    // 팀장인지 답하기
    public boolean isLeader() {
        return "팀장".equals(role);                      // 직급이 "팀장"이면 true
    }
}