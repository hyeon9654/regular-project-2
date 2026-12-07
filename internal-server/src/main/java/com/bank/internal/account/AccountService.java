package com.bank.internal.account;

import com.bank.internal.account.dto.AccountOpenRequest;
import com.bank.internal.account.dto.AccountOpenResponse;
import com.bank.internal.common.exception.BusinessException;
import com.bank.internal.member.MemberEntity;
import com.bank.internal.member.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;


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

    // 계좌 개설 (요청마다 새 계좌)
    @Transactional
    public AccountOpenResponse openAccount(AccountOpenRequest request) {
        MemberEntity member = memberRepository.findById(request.memberId())
                .orElseThrow(() -> new BusinessException(AccountErrorCode.MEMBER_NOT_FOUND)); // 없는 회원이면 404

        AccountEntity account = accountRepository.save(
                new AccountEntity(makeNewAccountNo(), member, request.passwordHash()));  // 새 계좌 줄 저장

        return new AccountOpenResponse(account.getAccountId(), account.getAccountNo()); // 새 계좌 (201)
    }
}
