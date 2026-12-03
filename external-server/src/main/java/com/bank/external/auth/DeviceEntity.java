package com.bank.external.auth;

import com.bank.external.common.entity.BaseTime;
import com.bank.external.member.MemberEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "device")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DeviceEntity extends BaseTime {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long deviceId;

    @Column(nullable = false, unique = true)
    private Long memberId;

    @Column(nullable = false, unique = true, length = 100)
    private String deviceUuid;                              // 앱이 만든 기기 식별값

    // 가입할 때 새 기기 줄 만들기
    public DeviceEntity(Long memberId, String deviceUuid) {
        this.memberId = memberId;        // 서버2가 돌려준 회원 번호
        this.deviceUuid = deviceUuid;    // 앱이 만들어 보낸 기기 UUID
    }
}
