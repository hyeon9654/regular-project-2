package external.auth;

import external.common.exception.BusinessException;
import external.queue.LedgerQueue;
import external.queue.QueueTypes;
import external.sms.SmsSender;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.concurrent.CustomizableThreadFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
class DeviceEnrollmentService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final DeviceEnrollmentStore store;
    private final LedgerQueue ledger;
    private final DeviceRepository devices;
    private final CredentialRepository credentials;
    private final PasswordEncoder passwords;
    private final PinCheckService pins;
    private final SmsSender sms;
    private final String dummyOtpHash;

    // 가입 여부나 SMS 제공자 응답 시간이 HTTP 접수 응답에 섞이지 않게 한다.
    private final ThreadPoolExecutor sender = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32), new CustomizableThreadFactory("device-enrollment-"));

    DeviceEnrollmentService(DeviceEnrollmentStore store, LedgerQueue ledger, DeviceRepository devices,
                            CredentialRepository credentials, PasswordEncoder passwords,
                            PinCheckService pins, SmsSender sms) {
        this.store = store;
        this.ledger = ledger;
        this.devices = devices;
        this.credentials = credentials;
        this.passwords = passwords;
        this.pins = pins;
        this.sms = sms;
        this.dummyOtpHash = passwords.encode(UUID.randomUUID().toString());
    }

    String start(String phone, String deviceUuid, String source) {
        String id = UUID.randomUUID().toString();
        try {
            if (store.allow("send-source", source, 60, 60)
                    && store.allow("send-global", "all", 120, 60)
                    && store.open(phone, id, deviceUuid)) {
                sender.execute(() -> sendOtp(phone, deviceUuid, id));
            }
        } catch (RejectedExecutionException error) {
            log.warn("기기 등록 문자 대기열이 가득 찼습니다");
        } catch (RuntimeException error) {
            log.warn("기기 등록 접수 실패 ({})", error.getClass().getSimpleName());
            throw new BusinessException(AuthErrorCode.DEVICE_ENROLLMENT_UNAVAILABLE);
        }
        return id;
    }

    void complete(String phone, String deviceUuid, String id, String code, String pin, String source) {
        try {
            if (!store.allow("verify-source", source, 60, 60)
                    || !store.allow("verify-global", "all", 120, 60)) {
                throw invalid();
            }
            var challenge = store.claim(phone, id, deviceUuid);
            // 존재하지 않는 요청에도 같은 비용으로 비교하고 성공 분기에는 들어가지 않는다.
            boolean matches = passwords.matches(code, challenge == null ? dummyOtpHash : challenge.otpHash());
            if (challenge == null) throw invalid();
            if (!matches) {
                store.release(phone, id);
                throw invalid();
            }
            if (!store.consume(phone, id)) throw invalid();

            if (!challenge.memberId().equals(findMember(phone))
                    || !store.allow("pin-member", challenge.memberId().toString(), 5, 600)) {
                throw new BusinessException(AuthErrorCode.DEVICE_ENROLLMENT_RESTART);
            }
            // PIN 실패 횟수는 기기 변경 트랜잭션과 별도로 저장된다.
            pins.checkPin(challenge.memberId(), pin);
            if (devices.replaceDeviceUuid(challenge.memberId(), challenge.oldUuid(), deviceUuid) != 1) {
                throw new BusinessException(AuthErrorCode.DEVICE_ENROLLMENT_RESTART);
            }
        } catch (BusinessException error) {
            throw error;
        } catch (RuntimeException error) {
            log.warn("기기 등록 검증 실패 ({})", error.getClass().getSimpleName());
            throw new BusinessException(AuthErrorCode.DEVICE_ENROLLMENT_UNAVAILABLE);
        }
    }

    private void sendOtp(String phone, String deviceUuid, String id) {
        try {
            Long memberId = findMember(phone);
            if (memberId == null || !credentials.existsById(memberId)
                    || devices.existsByDeviceUuid(deviceUuid)) return;
            var previous = devices.findByMemberId(memberId);
            if (previous.isEmpty()) return;
            String code = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
            if (!store.ready(phone, id, memberId, previous.get().getDeviceUuid(), passwords.encode(code))) return;
            try {
                sms.sendDeviceEnrollment(phone, "[FINK] 새 기기 등록 인증번호 " + code + " (3분 안에 입력해 주세요)");
            } catch (BusinessException error) {
                store.discardUnsent(phone, id);
            }
        } catch (RuntimeException error) {
            log.warn("기기 등록 문자 처리 실패 ({})", error.getClass().getSimpleName());
        }
    }

    private Long findMember(String phone) {
        try {
            var result = ledger.ask(QueueTypes.FIND_DEVICE_ENROLLMENT_MEMBER, null,
                    Map.of("phone", phone), MemberMatch.class);
            return result.memberId();
        } catch (RuntimeException error) {
            throw new BusinessException(AuthErrorCode.DEVICE_ENROLLMENT_UNAVAILABLE);
        }
    }

    private BusinessException invalid() {
        return new BusinessException(AuthErrorCode.DEVICE_ENROLLMENT_INVALID);
    }

    @PreDestroy
    void stopSender() {
        sender.shutdownNow();
    }

    record MemberMatch(Long memberId) {}
}
