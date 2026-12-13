package external.account;

import external.account.dto.AccountOpenRequest;
import external.account.dto.AccountOpenResponse;
import external.account.dto.InternalAccountRequest;
import external.account.dto.InternalAccountResponse;
import external.auth.PinCheckService;
import external.common.exception.BusinessException;
import external.idcard.*;
import external.queue.BusyStore;
import external.queue.QueueTypes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

// 고객 계좌 개설 (PIN 확인 → 비밀번호 해시 → 서버2에 계좌 추가)
@Slf4j
@Service
@RequiredArgsConstructor
class AccountService {

    private final PinCheckService pinCheckService;                    // 간편비밀번호 확인 (실패 횟수,잠금 포함)
    private final PasswordEncoder passwordEncoder;
    private final AccountSendService accountSendService;              // 서버2에 계좌 개설 보내기
    private final IdCardStore idCardStore;                            // 신분증 통과 표시 (Redis)
    private final FaceService faceService;                            // 얼굴 통과 확인
    private final IdCardCopyService idCardCopyService;                // 신분증 사본 저장
    private final BusyStore busyStore;                                // "처리 중" 쪽지 (따닥 막기)

    // 계좌 개설 (서버2를 부르므로 @Transactional을 붙이지 않음)
    public AccountOpenResponse openAccount(Long memberId, AccountOpenRequest request) {
        if (!idCardStore.isDone(memberId)) {                          // 0. 10분 안에 신분증 확인을 통과했나
            throw new BusinessException(IdCardErrorCode.IDCARD_NOT_DONE);
        }
        if (!faceService.isDone(memberId)) {                          // 0-1. 이 신분증 사진으로 얼굴 확인을 통과했나
            throw new BusinessException(IdCardErrorCode.FACE_NOT_DONE);
        }
        pinCheckService.checkPin(memberId, request.pin());            // 1. 본인 확인 (틀리면 여기서 에러)
        String requestId = UUID.randomUUID().toString();              // 1-1. 이번 개설 요청번호 (나중에 "됐어요?" 물을 때 씀)
        if (!busyStore.start(QueueTypes.OPEN_ACCOUNT, memberId, requestId)) {   // 1-2. "개설 중" 쪽지가 없을 때만 적기
            throw new BusinessException(AccountErrorCode.OPEN_IN_PROGRESS);     //  이미 접수된 개설이 있음 → 409
        }

        String passwordHash = passwordEncoder.encode(request.accountPassword());   // 2. 4자리 → 해시 (원래 값은 안 보냄)
        Optional<ReadyCopy> copy = idCardCopyService.findReady(memberId);          // 2-1. 저장할 사본 꺼내기 (저장을 끈 PC면 빈 상자)
        Optional<InternalAccountResponse> account;                    // 서버2 결과 상자 (아래에서 채움)
        try {
            copy.ifPresent(ready -> idCardCopyService.saveCopy(ready));  // 2-2. 있으면 S3와 DB1에 저장
            account = accountSendService.submitAccount(requestId,
                    new InternalAccountRequest(memberId, passwordHash));           // 3. 서버2에 마감 없이 맡김
        } catch (RuntimeException error) {                            // 사본 저장 실패, 서버2 실패 답, Redis 끊김
            busyStore.finish(QueueTypes.OPEN_ACCOUNT, memberId);      // 쪽지 떼기
            throw error;                                              // 에러는 그대로 앱까지
        }

        idCardStore.deleteAll(memberId);                              // 4. 접수됐으니 신분증 보관분 모두 지움 (사본은 이미 저장됨)
        faceService.deleteDone(memberId);                             // 4-1. 얼굴 통과 표시도 지움

        if (account.isEmpty()) {                                      // 5초 안에 안 끝남 = 접수만 됨
            return new AccountOpenResponse(null, 0L, requestId);      // 202용: 요청번호만 줌 (쪽지는 남겨 둠)
        }

        busyStore.finish(QueueTypes.OPEN_ACCOUNT, memberId);          // 끝났으니 쪽지 떼기
        Long accountId = account.get().accountId();                   // 상자에서 계좌 ID

        try {                                                         // 4-2. 사본 기록에 계좌 ID 적기
            copy.ifPresent(ready -> idCardCopyService.addAccountId(ready, accountId));  // 사본이 있으면 계좌 ID 채우기
        } catch (RuntimeException error) {                            // 적지 못해도 계좌는 이미 생겼으니
            log.error("사본에 계좌 ID 적기 실패: accountId={}", accountId, error);  // 로그만 남기고 계속
        }

        return new AccountOpenResponse(account.get().accountNo(), 0L, null); // 5. 새 계좌라 잔액 0, 끝났으니 요청번호는 안 줌
    }

    // 접수된 계좌 개설이 어떻게 됐는지 알려 준다. 끝났으면 마무리까지 (findOpen = 개설 찾기)
    public AccountOpenResponse findOpen(Long memberId) {
        String requestId = busyStore.find(QueueTypes.OPEN_ACCOUNT, memberId);   // 1. 쪽지에서 요청번호 꺼내기
        if (requestId == null) {                                                // 쪽지가 없음 (안 했거나 이미 끝남)
            throw new BusinessException(AccountErrorCode.OPEN_NOT_FOUND);       // 404
        }

        Optional<InternalAccountResponse> account;                              // 서버2 결과 상자
        try {
            account = accountSendService.findResult(requestId);                 // 2. 결과판 읽기
        } catch (BusinessException error) {                                     // 3-나. 서버2가 실패로 끝냄
            busyStore.finish(QueueTypes.OPEN_ACCOUNT, memberId);                // 쪽지 떼기 (다시 신청할 수 있게)
            throw error;                                                        // 에러는 그대로 앱까지
        }

        if (account.isEmpty()) {                                                // 3-가. 아직 처리 중
            return new AccountOpenResponse(null, 0L, requestId);                // 202용: 요청번호만
        }

        busyStore.finish(QueueTypes.OPEN_ACCOUNT, memberId);                    // 3-다. 끝났으니 쪽지 떼기
        Long accountId = account.get().accountId();                             // 상자에서 계좌 ID
        try {
            idCardCopyService.addLateAccountId(memberId, accountId);            // 사본에 계좌 ID 적기
        } catch (RuntimeException error) {                                      // 적지 못해도 계좌는 이미 생겼으니
            log.error("사본에 늦게 계좌 ID 적기 실패: accountId={}", accountId, error);  // 로그만 남기고 계속
        }
        return new AccountOpenResponse(account.get().accountNo(), 0L, null);    // 201용: 계좌번호
    }
}