package com.bank.external.auth;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface DeviceRepository extends JpaRepository<DeviceEntity, Long> {
    Optional<DeviceEntity> findByDeviceUuid(String deviceUuid); // deviceUuid로 DeviceEntity 찾기
    boolean existsByDeviceUuid(String deviceUuid); // 이 기기가 이미 등록돼 있으면 true
}
