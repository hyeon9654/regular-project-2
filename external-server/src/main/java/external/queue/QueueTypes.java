package external.queue;

// 큐 일 종류 이름 모음 (서버2의 QueueTypes와 글자가 같아야 함)
public final class QueueTypes {                                 // final: 물려받아 바꾸지 못하게

    public static final String ADD_MEMBER = "ADD_MEMBER";       // 회원 추가 (가입)
    public static final String FIND_DEVICE_ENROLLMENT_MEMBER = "FIND_DEVICE_ENROLLMENT_MEMBER";
    public static final String SAME_PERSON = "SAME_PERSON";     // 신분증 이름·생년월일이 회원과 같은지
    public static final String OPEN_ACCOUNT = "OPEN_ACCOUNT";   // 계좌 개설
    public static final String FIND_PROFILE = "FIND_PROFILE";   // 내 정보 보기
    public static final String CHANGE_INFO = "CHANGE_INFO";     // 이메일·주소 바꾸기
    public static final String FIND_ACCOUNTS = "FIND_ACCOUNTS"; // 내 계좌 목록 찾기
    public static final String FIND_RECIPIENT = "FIND_RECIPIENT"; // 받는 사람 찾기 (계좌번호로)
    public static final String FIND_RECENT = "FIND_RECENT";     // 최근 보낸 받는 사람 목록
    public static final String FIND_BALANCE = "FIND_BALANCE";   // 계좌 잔액 찾기
    public static final String FIND_HISTORY = "FIND_HISTORY";   // 계좌 거래 내역 찾기
    public static final String COPY_RANGE = "COPY_RANGE";       // 사본 범위 (지금 계좌·거래 마지막 번호)
    public static final String COPY_ACCOUNTS = "COPY_ACCOUNTS"; // 사본용 계좌 한 쪽
    public static final String COPY_ENTRIES = "COPY_ENTRIES";   // 사본용 거래 한 쪽
    public static final String FIND_POSTING = "FIND_POSTING";   // 거래 결과 찾기 (요청번호로, 이체 결과 다시 확인)
    public static final String SEND_MONEY = "SEND_MONEY";       // 돈 보내기 (이체·입출금 원장 기록, 마감 없는 submit)

    private QueueTypes() {                                      // 객체로 만들 일이 없으니 생성자를 막음
    }
}
