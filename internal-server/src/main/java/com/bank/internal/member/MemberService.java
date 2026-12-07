package com.bank.internal.member;

import com.bank.internal.common.exception.BusinessException;
import com.bank.internal.member.dto.MemberAddRequest;
import com.bank.internal.member.dto.MemberAddResponse;
import com.bank.internal.member.dto.SamePersonRequest;
import com.bank.internal.member.dto.SamePersonResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

// 회원 등록 (DB2 원장 member·profile에 새 줄 추가)
@Service
@RequiredArgsConstructor
class MemberService {

    private final MemberRepository memberRepository;
    private final ProfileRepository profileRepository;
    private final MemberNoMaker memberNoMaker;           // 회원 코드 만들기

    private static final int MAX_TRY = 5;                // 회원 코드 만들기 최대 횟수

    // 아무도 안 쓰는 회원 코드 만들기 (5번 다 겹치면 TRY_AGAIN 503)
    private String makeNewMemberNo() {
        for (int i = 0; i < MAX_TRY; i++) {
            String memberNo = memberNoMaker.make();
            if (!memberRepository.existsByMemberNo(memberNo)) {   // 아무도 안 쓰면 이 코드로 결정
                return memberNo;
            }
        }
        throw new BusinessException(MemberErrorCode.TRY_AGAIN);
    }

    // 회원 추가 (같은 사람이 다시 보내면 기존 회원을 돌려줌)
    @Transactional
    public MemberAddResponse addMember(MemberAddRequest request) {
        Optional<ProfileEntity> found = profileRepository.findFirstByPhoneOrderByProfileIdDesc(request.phone()); // 이 번호로 저장된 가장 최근 줄
        if (found.isPresent()) {    // 값 있으면
            MemberEntity owner = found.get().getMember();                     // 그 줄의 주인 회원
            ProfileEntity latest = profileRepository.findFirstByMemberOrderByVersionDesc(owner).orElseThrow(); // 주인의 최신 판 (위에서 찾았으니 반드시 있음)
            if (latest.hasPhone(request.phone()) && latest.isNowUsing()) {    // 지금도 이 번호를 쓰는 중
                if (owner.isSamePerson(request.name(), request.birthDate())) {
                    return new MemberAddResponse(owner.getMemberId(), owner.getMemberNo(), false); // 같은 사람이 다시 보냄 -> 기존 회원 (200)
                }
                throw new BusinessException(MemberErrorCode.PHONE_TAKEN);       // 다른 사람이 쓰는 번호 (409)
            }
        }

        MemberEntity member = memberRepository.save(new MemberEntity(makeNewMemberNo(), request.name(), request.birthDate())); // 회원 줄 저장
        profileRepository.save(ProfileEntity.first(member, request.phone(), request.email(), request.address()));              // 회원 정보 1판 저장
        return new MemberAddResponse(member.getMemberId(), member.getMemberNo(), true); // 새로 만듦 (201)
    }

    // 같은 사람인지 묻기 (신분증 이름·생년월일 vs 원장 회원)
    @Transactional(readOnly = true)                                    // 읽기만 하는 일 (원장에 아무것도 안 씀)
    public SamePersonResponse checkSamePerson(Long memberId, SamePersonRequest request) {
        MemberEntity member = memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(MemberErrorCode.MEMBER_NOT_FOUND));  // 없으면 404
        boolean same = member.isSamePerson(request.name(), request.birthDate());
        return new SamePersonResponse(same);
    }
}