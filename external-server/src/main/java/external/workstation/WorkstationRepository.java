package external.workstation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface WorkstationRepository extends JpaRepository<WorkstationEntity, Long> {

    Optional<WorkstationEntity> findByDeviceName(String deviceName);         // PC 이름으로 찾기 (등록·해지할 때)

    Optional<WorkstationEntity> findByDeviceKeyHash(String deviceKeyHash);   // 인증서 해시로 찾기 (로그인할 때)
}