package external.idcard;

import external.idcard.tool.PhotoSaveService;
import external.common.exception.BusinessException;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Optional;

// 신분증 사본을 남기는 순서를 정하는 곳
@Service
@RequiredArgsConstructor
public class IdCardCopyService {

    @Value("${idcard.copy-on:true}")
    private boolean copyOn;                                            // 사본 저장을 켰는지

    private final IdCardStore idCardStore;                             // 가린 사진, 신분증 통과 표시
    private final FaceStore faceStore;                                 // 얼굴 통과 표시, 점수
    private final PhotoSaveService photoSaveService;                   // S3에 사진 올리기
    private final IdentityRepository identityRepository;               // DB1 identity 테이블

    // 저장할 사본 꺼내기 (신분증과 얼굴을 모두 통과한 사진만, 저장을 끈 PC면 빈 상자)
    public Optional<ReadyCopy> findReady(Long memberId) {
        if (!copyOn) {                                                 // 사본 저장을 끈 PC면
            return Optional.empty();                                   // 빈 상자 (저장할 것 없음)
        }
        HiddenPhoto card = idCardStore.findPhoto(memberId);            // 1. 보관된 가린 사진
        if (card == null || !idCardStore.isDone(memberId)) {           // 사진이 없거나 "맞아요"를 안 했으면
            throw new BusinessException(IdCardErrorCode.IDCARD_NOT_DONE);   // 400
        }
        Float score = faceStore.findScore(memberId);                   // 2. 얼굴 점수
        if (score == null || !faceStore.isDone(memberId, card.cardId())) {  // 점수가 없거나 다른 사진으로 통과했으면
            throw new BusinessException(IdCardErrorCode.FACE_NOT_DONE);     // 400
        }
        return Optional.of(new ReadyCopy(memberId, card, score));           // 3. 한 묶음으로 돌려주기
    }

    // 사본 저장 (S3에 올리고 DB1에 기록, 같은 사진은 한 번만)
    public void saveCopy(ReadyCopy copy) {
        if (identityRepository.findByCardId(copy.card().cardId()).isPresent()) {  // 1. 이 사진을 이미 저장했으면 (재시도)
            return;                                                    // 아무것도 안 하고 끝
        }
        String photoKey = photoSaveService.save(copy.card());          // 2. S3에 올리기 (실패하면 502)
        identityRepository.save(new IdentityEntity(copy, photoKey));   // 3. DB1에 한 줄 추가
    }

    // 저장한 기록에 개설한 계좌 ID 적기
    @Transactional
    public void addAccountId(ReadyCopy copy, Long accountId) {
        identityRepository.findByCardId(copy.card().cardId())          // 1. 사진 번호로 기록 찾기
                .ifPresent(identity -> identity.addAccountId(accountId));  // 2. 있으면 계좌 ID 적기
    }

    // 늦게 끝난 개설: 이 회원의 계좌 ID가 빈 사본에 계좌 ID 적기 (사본을 안 남겼으면 아무것도 안 함) (addLateAccountId = 늦게 계좌 ID 적기)
    @Transactional
    public void addLateAccountId(Long memberId, Long accountId) {
        identityRepository.findFirstByMemberIdAndAccountIdIsNullOrderByIdentityIdDesc(memberId)  // 1. 계좌 ID가 빈 최근 사본 찾기
                .ifPresent(identity -> identity.addAccountId(accountId));             // 2. 있으면 계좌 ID 적기
    }
}