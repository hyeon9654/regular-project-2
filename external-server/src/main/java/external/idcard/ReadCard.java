package external.idcard;

// 한 번 찍은 신분증 (사진 번호 + 읽은 값) , 찍을 때마다 새 번호를 붙여, 어느 사진으로 통과했는지 알 수 있게 한다
record ReadCard(
        String cardId,       // 찍을 때마다 새로 만드는 번호
        IdCardInfo info      // 이름·생년월일·발급일자
) {
}
