package external.market.model.entity;

import external.common.entity.BaseTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    시황 사용자 ( market.analyst , 초대제 )
    시황 터미널에 초대된 직원만 한 줄씩 있다 ( 로그인은 직원 웹 로그인을 그대로 쓴다 )
    예 ) 1 | TEST-001 | 관리자 | | 2026-12-11 15:20:00
    예측 ( prediction ) 은 직원 번호가 아니라 이 표의 사용자 번호 ( user_id ) 로 남긴다
    created_at ( 가입 일시 ) 은 BaseTime 이 채운다
*/

@Entity
@Table (name = "analyst" , schema = "market")
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class AnalystEntity extends BaseTime {

    @Id
    @GeneratedValue (strategy = GenerationType.IDENTITY)
    private Long userId;                    // 사용자 번호

    @Column (nullable = false , unique = true , length = 20)
    private String employeeNo;              // 사번 ( 직원 표 employee 의 employee_no )

    @Column (nullable = false , length = 10)
    private String role;                    // 권한 : 관리자 , 사용자

    private Long invitedBy;                 // 초대한 사람 ( 사용자 번호 , 처음 관리자는 비어 있음 )
}
