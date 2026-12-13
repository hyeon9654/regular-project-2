package external.member;

import external.auth.PinCheckService;
import external.member.dto.InfoChangeRequest;
import external.member.dto.MyInfoResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

// 회원정보 보기·수정 (서버2를 부르므로 @Transactional을 붙이지 않음)
@Service
@RequiredArgsConstructor
class MemberService {

    private final PinCheckService pinCheckService;                  // PIN 확인 (계좌 개설과 같은 것)
    private final MemberSendService memberSendService;              // 서버2에 큐로 묻는 곳

    // 내 정보 보기
    MyInfoResponse findMyInfo(Long memberId) {
        return memberSendService.findInfo(memberId);                // 서버2 원장의 최신 판
    }

    // 이메일·주소 바꾸기
    MyInfoResponse changeMyInfo(Long memberId, InfoChangeRequest request) {
        pinCheckService.checkPin(memberId, request.pin());          // 1. 본인 확인 (틀리면 여기서 에러)
        return memberSendService.changeInfo(memberId, request);     // 2. 서버2에 바꾸라고 보냄
    }
}