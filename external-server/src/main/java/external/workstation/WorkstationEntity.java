package external.workstation;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "workstation")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)       // JPA만 쓰는 빈 생성자
public class WorkstationEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)  // 번호는 DB가 1씩 늘려 줌
    private Long workstationId;                          // PC 번호 → workstation_id

    @Column(nullable = false, unique = true, length = 30)
    private String deviceName;                           // PC 이름 (BANK-PC-001) → device_name

    @Column(nullable = false, unique = true, length = 64)
    private String deviceKeyHash;                        // 인증서의 SHA-256 해시 64자리 → device_key_hash

    @Column(nullable = false, length = 10)
    private String status;                               // "등록" 또는 "해지"

    @Column(nullable = false)
    private LocalDateTime createdAt;                     // 상태가 바뀐 시각 → created_at
}