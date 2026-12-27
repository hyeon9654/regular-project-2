package internal.member;

import internal.common.exception.BusinessException;
import internal.member.dto.*;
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

    @Transactional(readOnly = true)
    public Long findDeviceEnrollmentMember(String phone) {
        var owner = profileRepository.findFirstByPhoneOrderByProfileIdDesc(phone);
        if (owner.isEmpty()) return null;
        var member = owner.get().getMember();
        return profileRepository.findFirstByMemberOrderByVersionDesc(member)
                .filter(profile -> profile.isNowUsing() && profile.hasPhone(phone))
                .map(profile -> member.getMemberId())
                .orElse(null);
    }

    // 지금 쓰는 최신 판 찾기 (회원 없으면 404, 탈퇴했으면 409) - 조회·수정이 같이 씀
    private ProfileEntity findNowProfile(Long memberId) {
        MemberEntity member = memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(MemberErrorCode.MEMBER_NOT_FOUND));   // 1. 회원 없음 404
        ProfileEntity latest = profileRepository.findFirstByMemberOrderByVersionDesc(member)
                .orElseThrow(() -> new BusinessException(MemberErrorCode.MEMBER_NOT_FOUND));   // 2. 판이 하나도 없으면 회원이 없는 것과 같음
        if (!latest.isNowUsing()) {                                                            // 3. 최신 판이 탈퇴 줄
            throw new BusinessException(MemberErrorCode.MEMBER_LEFT);                          //    409
        }
        return latest;
    }

    // 판 한 줄 → 답 (이름·회원 코드는 member에서, 나머지는 판에서)
    private ProfileResponse toResponse(ProfileEntity profile) {
        MemberEntity member = profile.getMember();                                             // 이 판의 주인 회원
        return new ProfileResponse(member.getMemberNo(), member.getName(),
                profile.getPhone(), profile.getEmail(), profile.getAddress(), profile.getVersion());
    }

    // 내 정보 찾기
    @Transactional(readOnly = true)                                                            // 읽기만 함
    public ProfileResponse findProfile(Long memberId) {
        return toResponse(findNowProfile(memberId));
    }

    // 이메일·주소 바꾸기 (바뀐 게 있으면 다음 판 줄을 새로 쌓는다)
    @Transactional
    public ProfileResponse changeInfo(Long memberId, InfoChangeRequest request) {
        ProfileEntity latest = findNowProfile(memberId);                                       // 1~3. 지금 판
        if (latest.isSameInfo(request.email(), request.address())) {                           // 4. 바뀐 게 없음
            return toResponse(latest);                                                         //    새 판 없이 지금 값
        }
        ProfileEntity next = latest.makeNext(latest.getPhone(), request.email(), request.address()); // 5. 연락처는 그대로, 이메일·주소만 새 값
        return toResponse(profileRepository.save(next));                                       //    새 줄 저장 후 답
    }
}
