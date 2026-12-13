package internal.account;

import internal.account.dto.AccountOpenRequest;
import internal.account.dto.AccountOpenResponse;
import internal.common.exception.BusinessException;
import internal.member.MemberEntity;
import internal.member.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;


// 계좌 개설 (DB2 원장 account에 새 줄 추가)
@Service
@RequiredArgsConstructor
class AccountService {

    private final MemberRepository memberRepository;
    private final AccountRepository accountRepository;
    private final AccountNoMaker accountNoMaker;          // 계좌번호 만들기

    private static final int MAX_TRY = 5;                // 계좌번호 만들기 최대 횟수

    // 아무도 안 쓰는 계좌번호 만들기 (5번 다 겹치면 TRY_AGAIN 503)
    private String makeNewAccountNo() {
        for (int i = 0; i < MAX_TRY; i++) {
            String accountNo = accountNoMaker.make();
            if (!accountRepository.existsByAccountNo(accountNo)) {   // 아무도 안 쓰면 이 번호로 결정
                return accountNo;
            }
        }
        throw new BusinessException(AccountErrorCode.TRY_AGAIN);
    }

    // 계좌 개설 (같은 요청 번호면 만들어 둔 계좌)
    @Transactional
    public AccountOpenResponse openAccount(AccountOpenRequest request, String requestId) {
        Optional<AccountEntity> made = accountRepository.findByRequestId(requestId);  // 이 요청으로 이미 만든 계좌가 있나
        if (made.isPresent()) {                                                      // 있으면 (같은 요청을 또 처리하는 중)
            AccountEntity account = made.get();                                      // 상자에서 꺼내기
            return new AccountOpenResponse(account.getAccountId(), account.getAccountNo()); // 새로 안 만들고 그 계좌로 답
        }

        MemberEntity member = memberRepository.findById(request.memberId())
                .orElseThrow(() -> new BusinessException(AccountErrorCode.MEMBER_NOT_FOUND)); // 없는 회원이면 404

        AccountEntity account = accountRepository.save(
                new AccountEntity(makeNewAccountNo(), member, request.passwordHash(), requestId));  // 새 계좌 줄 저장

        return new AccountOpenResponse(account.getAccountId(), account.getAccountNo()); // 새 계좌 (201)
    }
}
