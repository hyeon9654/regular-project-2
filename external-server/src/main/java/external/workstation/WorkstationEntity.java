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

    private static final String ON = "등록";              // 쓸 수 있는 상태
    private static final String OFF = "해지";             // 못 쓰는 상태

    // 새 PC 줄 만들기 (처음 상태는 "등록")
    public WorkstationEntity(String deviceName, String deviceKeyHash) {
        this.deviceName = deviceName;                    // 인증서에 적힌 PC 이름
        this.deviceKeyHash = deviceKeyHash;              // 인증서 해시
        this.status = ON;                                // 등록 상태로 시작
        this.createdAt = LocalDateTime.now();            // 등록한 시각
    }

    // 지금 등록 상태인지 답하기
    public boolean isOn() {
        return ON.equals(status);                        // "등록"이면 true
    }

    // 해지된 PC를 새 인증서로 다시 등록하기
    public void useAgain(String newHash) {
        this.deviceKeyHash = newHash;                    // 새 인증서 해시로 바꾸기
        this.status = ON;                                // 다시 등록 상태로
        this.createdAt = LocalDateTime.now();            // 상태가 바뀐 시각
    }

    // PC 해지하기
    public void stop() {
        this.status = OFF;                               // 해지 상태로
        this.createdAt = LocalDateTime.now();            // 상태가 바뀐 시각
    }
}