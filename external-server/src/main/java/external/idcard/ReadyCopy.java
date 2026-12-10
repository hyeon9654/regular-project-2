package external.idcard;

// 저장할 준비가 된 신분증 사본 (회원 번호 + 가린 사진 + 얼굴 점수)
public record ReadyCopy(
        Long memberId,       // 회원 번호
        HiddenPhoto card,    // 가린 사진 (사진 번호·신분증 종류 포함)
        float faceScore      // 얼굴 닮은 점수
) {
}