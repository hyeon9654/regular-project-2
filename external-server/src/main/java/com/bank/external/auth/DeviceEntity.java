package com.bank.external.auth;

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
public class DeviceEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long deviceId;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false, unique = true)
    private MemberEntity member;                            // 이 기기의 주인

    @Column(nullable = false, unique = true, length = 100)
    private String deviceUuid;                              // 앱이 만든 기기 식별값

    @Column(nullable = false)
    private LocalDateTime registeredAt;                     // 등록한 시간

}
