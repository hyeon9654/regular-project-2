package external.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

public interface DeviceRepository extends JpaRepository<DeviceEntity, Long> {
    Optional<DeviceEntity> findByDeviceUuid(String deviceUuid); // deviceUuid로 DeviceEntity 찾기
    boolean existsByDeviceUuid(String deviceUuid); // 이 기기가 이미 등록돼 있으면 true
    Optional<DeviceEntity> findByMemberId(Long memberId);

    @Modifying
    @Transactional
    @Query("""
            update DeviceEntity device set device.deviceUuid = :newUuid
            where device.memberId = :memberId and device.deviceUuid = :oldUuid
            and not exists (select 1 from DeviceEntity other where other.deviceUuid = :newUuid)
            """)
    int replaceDeviceUuid(@Param("memberId") Long memberId,
                          @Param("oldUuid") String oldUuid, @Param("newUuid") String newUuid);
}
