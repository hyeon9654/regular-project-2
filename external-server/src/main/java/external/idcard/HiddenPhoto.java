package external.idcard;

// 뒷자리를 가린 신분증 사진 (사진 번호 + 사진)
public record HiddenPhoto(
        String cardId,       // 이 사진의 번호
        IdType idType,       // 신분증 종류 (RESIDENT / DRIVER)
        byte[] photo         // 뒷자리를 검게 칠한 jpg

) {
}