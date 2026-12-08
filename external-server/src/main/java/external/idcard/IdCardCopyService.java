package external.idcard;

import external.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

// 신분증 사본을 남기는 순서를 정하는 곳
@Service
@RequiredArgsConstructor
public class IdCardCopyService {

    private final IdCardStore idCardStore;                             // 가린 사진, 신분증 통과 표시
    private final FaceStore faceStore;                                 // 얼굴 통과 표시, 점수

    // 저장할 사본 꺼내기 (신분증과 얼굴을 모두 통과한 사진만)
    public ReadyCopy findReady(Long memberId) {
        HiddenPhoto card = idCardStore.findPhoto(memberId);            // 1. 보관된 가린 사진
        if (card == null || !idCardStore.isDone(memberId)) {           // 사진이 없거나 "맞아요"를 안 했으면
            throw new BusinessException(IdCardErrorCode.IDCARD_NOT_DONE);   // 400
        }
        Float score = faceStore.findScore(memberId);                   // 2. 얼굴 점수
        if (score == null || !faceStore.isDone(memberId, card.cardId())) {  // 점수가 없거나 다른 사진으로 통과했으면
            throw new BusinessException(IdCardErrorCode.FACE_NOT_DONE);     // 400
        }
        return new ReadyCopy(memberId, card, score);                   // 3. 한 묶음으로 돌려주기
    }
}