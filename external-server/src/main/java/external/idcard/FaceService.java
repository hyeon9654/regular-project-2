package external.idcard;

import external.idcard.tool.FaceCompareService;
import external.idcard.tool.PhotoFixer;
import external.common.audit.Audit;
import external.common.audit.AuditMember;
import external.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

// 얼굴 확인 순서를 정하는 곳
@Slf4j
@Service
@RequiredArgsConstructor
public class FaceService {

    private static final int MAX_TRY = 5;                              // 1시간에 할 수 있는 횟수
    private static final float PASS_SCORE = 80F;                       // 이 점수 이상이면 같은 사람
    private final IdCardStore idCardStore;                             // 신분증 통과 표시, 가린 사진
    private final PhotoFixer photoFixer;                               // 셀카 확인하고 세우기
    private final FaceStore faceStore;                                 // 시도 횟수, 얼굴 통과 표시
    private final FaceCompareService faceCompareService;               // AWS에 비교 부탁
    @Value("${face.check-on:true}")
    private boolean checkOn;                                           // 얼굴 확인을 켰는지

    // 얼굴 확인 (셀카가 신분증 사진과 같은 사람이면 통과 표시)
    @Audit("얼굴 확인")
    public void checkFace(@AuditMember Long memberId, MultipartFile selfie) {
        HiddenPhoto card = idCardStore.findPhoto(memberId);            // 1. 보관된 신분증 사진과 번호
        if (card == null || !idCardStore.isDone(memberId)) {           // 사진이 없거나 "맞아요"를 안 했으면
            throw new BusinessException(IdCardErrorCode.IDCARD_NOT_DONE);   // 400
        }
        byte[] selfiePhoto = photoFixer.fix(selfie);                   // 2. 셀카 확인하고 바로잡기 (사진이 아니면 400)
        if (faceStore.addTry(memberId) > MAX_TRY) {                    // 3. 횟수 +1, 6번째부터 막음
            throw new BusinessException(IdCardErrorCode.FACE_TRY_OVER);     // 429
        }
        float score = faceCompareService.compare(selfiePhoto, card.photo());// 4. AWS가 준 닮은 점수
        log.info("얼굴 비교 점수: {}", score);                           // 기준 점수를 조정할 때 보려고 남김
        if (score < PASS_SCORE) {                                      // 5. 기준보다 낮으면
            throw new BusinessException(IdCardErrorCode.FACE_NOT_SAME);     // 400
        }

        faceStore.markDone(memberId, card.cardId(), score);            // 6. 이 신분증 사진으로 통과했다고 점수와 함께 표시
    }

    // 지금 보관된 신분증 사진으로 얼굴 확인을 통과했는지 (계좌 개설이 물어봄)
    public boolean isDone(Long memberId) {
        if (!checkOn) {                                                // 얼굴 확인을 끈 PC면
            return true;                                               // 통과한 것으로 봄
        }
        String cardId = idCardStore.findCardId(memberId);              // 지금 보관된 사진 번호 (없으면 null)
        return faceStore.isDone(memberId, cardId);                     // 얼굴 통과 때의 번호와 같으면 true
    }

    // 얼굴 통과 표시 지우기 (계좌 개설에 성공하면)
    public void deleteDone(Long memberId) {
        faceStore.deleteDone(memberId);

    }
}