package external.idcard;

import external.common.audit.Audit;
import external.common.audit.AuditMember;
import external.common.exception.BusinessException;
import external.idcard.dto.IdCardReadResponse;
import external.idcard.dto.VisionResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;

// 신분증 확인 순서를 정하는 곳
@Service
@RequiredArgsConstructor
class IdCardService {

    private static final Set<String> IMAGE_TYPES = Set.of("image/jpeg", "image/png");  // 받는 사진 종류

    private final VisionReader visionReader;                       // 구글에 글자 읽기 부탁
    private final IdCardParser idCardParser;                       // 글자 → 이름·생년월일
    private final IdCardStore idCardStore;                         // Redis 10분 보관
    private final SamePersonSendService samePersonSendService;     // 서버2에 같은 사람인지 묻기
    private final PhotoFixer photoFixer;                           // 사진 세우고 줄이기
    private final BackNumberFinder numberFinder;                   // 주민번호 뒷자리 위치 찾기
    private final PhotoHider photoHider;                           // 사진에서 뒷자리 가리기

    // 신분증 읽기 (사진 → 읽은 값 보관 → 화면용 응답)
    IdCardReadResponse readCard(Long memberId, IdType idType, MultipartFile image) {
        // MultipartFile : 파일 업로드 요청(multipart/form-data)으로 온 파일을 담고, 이름표(getContentType)와 내용(getBytes)을 꺼낼 수 있다
        byte[] imageBytes = getBytes(image);                           // 1. 사진 확인하고 바이트로
        byte[] photo = photoFixer.fix(imageBytes);                     // 2. 똑바로 세우고 줄인 새 jpg
        VisionResponse.FullText fullText = visionReader.read(photo);   // 3. 구글이 읽은 글자와 위치
        IdCardInfo info = idCardParser.read(fullText.text(), idType)   // 4. 이름·생년월일 뽑기 (글자만 씀)
                .orElseThrow(() -> new BusinessException(IdCardErrorCode.TEXT_NOT_FOUND));  // 못 찾으면 422
        List<VisionResponse.Box> hideBoxes = numberFinder.find(fullText);       // 5. 가릴 뒷자리의 네모들
        if (hideBoxes.isEmpty()) {                                              // 하나도 못 찾았으면
            throw new BusinessException(IdCardErrorCode.NUMBER_NOT_FOUND);      // 422 다시 찍어 주세요
        }
        byte[] hiddenPhoto = photoHider.hide(photo, hideBoxes);             // 6. 뒷자리를 검게 칠한 사진
        ReadCard card = new ReadCard(UUID.randomUUID().toString(), info);   // 7. 새 번호를 붙이기
        idCardStore.savePhoto(memberId, card.cardId(), hiddenPhoto);        // 8. 가린 사진을 10분 보관
        idCardStore.saveRead(memberId, card);                               // 9. 10분 보관
        return IdCardReadResponse.from(info);                               // 10. 이름·생년월일·발급일자만 응답
    }

    // 사진 확인 → 바이트 (비었거나 jpg·png가 아니면 400)
    private byte[] getBytes(MultipartFile image) {
        if (image == null || image.isEmpty()                        // 파일이 안 왔거나 0바이트
                || image.getContentType() == null                    // 이름표가 없음 (Set.of는 null을 물으면 에러라서 먼저 막음)
                || !IMAGE_TYPES.contains(image.getContentType())) { // jpg·png가 아님
            throw new BusinessException(IdCardErrorCode.IMAGE_WRONG);
        }
        try {
            return image.getBytes();                               // MultipartFile: 앱이 올린 파일, getBytes로 내용 꺼냄
        } catch (IOException error) {                              // 파일을 읽다 실패
            throw new BusinessException(IdCardErrorCode.IMAGE_WRONG);
        }
    }

    // 신분증 확인 ("맞아요": 읽은 값이 이 회원 본인인지 서버2에 묻고 통과 표시)
    @Audit("신분증 확인")                                               // 성공·실패를 audit 테이블에 남김 (실패면 에러 코드까지)
    public void confirmCard(@AuditMember Long memberId) {             // @AuditMember: 이 값이 대상 고객 번호라고 표시
        ReadCard card = idCardStore.findRead(memberId);               // 1. 10분 안에 읽어 둔 값
        if (card == null) {                                           // 안 찍었거나 10분 지남
            throw new BusinessException(IdCardErrorCode.READ_NOT_FOUND);   // 400
        }
        if (!samePersonSendService.check(memberId, card.info())) {         // 2. 서버2에 물어봄 (연결 문제면 503·502)
            throw new BusinessException(IdCardErrorCode.NOT_SAME_PERSON);  // 400 가입 정보와 다름
        }
        idCardStore.markDone(memberId, card.cardId());                // 3. 통과 표시 10분 (계좌 개설이 확인함)
        idCardStore.deleteRead(memberId);                             // 4. 읽은 값은 다 썼으니 지움
    }
}