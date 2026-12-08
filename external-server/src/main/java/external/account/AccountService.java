package external.account;

import external.account.dto.AccountOpenRequest;
import external.account.dto.AccountOpenResponse;
import external.account.dto.InternalAccountRequest;
import external.account.dto.InternalAccountResponse;
import external.auth.PinCheckService;
import external.common.exception.BusinessException;
import external.idcard.FaceService;
import external.idcard.IdCardErrorCode;
import external.idcard.IdCardStore;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

// 고객 계좌 개설 (PIN 확인 → 비밀번호 해시 → 서버2에 계좌 추가)
@Service
@RequiredArgsConstructor
class AccountService {

    private final PinCheckService pinCheckService;                    // 간편비밀번호 확인 (실패 횟수,잠금 포함)
    private final PasswordEncoder passwordEncoder;
    private final AccountSendService accountSendService;              // 서버2에 계좌 개설 보내기
    private final IdCardStore idCardStore;                            // 신분증 통과 표시 (Redis)
    private final FaceService faceService;                            // 얼굴 통과 확인

    // 계좌 개설 (서버2를 부르므로 @Transactional을 붙이지 않음)
    public AccountOpenResponse openAccount(Long memberId, AccountOpenRequest request) {
        if (!idCardStore.isDone(memberId)) {                          // 0. 10분 안에 신분증 확인을 통과했나
            throw new BusinessException(IdCardErrorCode.IDCARD_NOT_DONE);
        }
        if (!faceService.isDone(memberId)) {                          // 0-1. 이 신분증 사진으로 얼굴 확인을 통과했나
            throw new BusinessException(IdCardErrorCode.FACE_NOT_DONE);
        }
        pinCheckService.checkPin(memberId, request.pin());            // 1. 본인 확인 (틀리면 여기서 에러)

        String passwordHash = passwordEncoder.encode(request.accountPassword());   // 2. 4자리 → 해시 (원래 값은 안 보냄)

        InternalAccountResponse account = accountSendService.addAccount(
                new InternalAccountRequest(memberId, passwordHash));  // 3. 서버2에 계좌 추가

        idCardStore.deleteAll(memberId);                              // 4. 계좌가 생겼으니 신분증 보관분 모두 지움
        faceService.deleteDone(memberId);                             // 4-1. 얼굴 통과 표시도 지움

        return new AccountOpenResponse(account.accountNo(), 0L);      // 5. 새 계좌라 잔액 0
    }
}