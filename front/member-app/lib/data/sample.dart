import "../common/format.dart";
import "models.dart";

// 예시 값 ( 원본 화면 M1 - M47 에 적힌 값 , 서버에 붙이면 쓰지 않는다 )
class Sample {

  // 1. 회원
  static const String memberName = "홍길동";
  static const String phone = "01012345678";
  static const String birth = "1990.05.14";
  static const String rrn = "900514-1******";             // 주민등록번호는 앞 7자리만 둔다

  // 2. 계좌번호
  static const String a1 = "110-234-567890";
  static const String a2 = "110-581-003412";
  static const String blockedNo = "110-427-306918";     // 예시에서 이 계좌로 보내면 이상거래로 거절된다

  // 3. 지금 상태 ( 처음은 동결되기 전 )
  static DateTime now = DateTime( 2026, 11, 26, 9, 40 );
  static DateTime balanceAt = DateTime( 2026, 11, 26, 9, 30 );
  static List<Account> accounts = makeAccounts( 1284500, false );
  static List<Deal> deals = beforeDeals();
  static int count = 0;                                  // 예시에서 만든 거래 수
  static int readCount = 0;                              // 소명 진행을 조회한 수
  static Explain explain = checking( "EX-20261126-0031", 2 );

  // 내 통장 두 개
  static List<Account> makeAccounts( int balance, bool frozen ) {
    return [
      Account( id: 1, no: a1, name: "입출금 통장", balance: balance, frozen: frozen ),
      Account( id: 2, no: a2, name: "입출금 통장", balance: 0 ),
    ];
  }

  // 4. 거래 ( 동결되기 전 , 09:30 까지 )
  static List<Deal> beforeDeals() {
    return [
      Deal( accountNo: a1, type: "입금", name: "이지은", otherNo: "1002-845-330912", amount: 300000, after: 1284500, status: "완료", txNo: "TX-20261126-004790", at: DateTime( 2026, 11, 26, 9, 12 ) ),
      Deal( accountNo: a1, type: "출금", name: "앱 출금", amount: -100000, after: 984500, status: "완료", txNo: "TX-20261125-003310", requestNo: "RQ-20261125-0377", at: DateTime( 2026, 11, 25, 19, 40 ) ),
      Deal( accountNo: a1, type: "이체출금", name: "박서준", otherNo: "110-998-120455", amount: -32000, after: 1084500, status: "완료", txNo: "TX-20261125-001540", requestNo: "RQ-20261125-0310", at: DateTime( 2026, 11, 25, 12, 3 ) ),
      Deal( accountNo: a1, type: "출금", name: "관리비 자동이체", amount: -186000, after: 1116500, status: "완료", txNo: "TX-20261124-002980", at: DateTime( 2026, 11, 24, 18, 20 ) ),
      Deal( accountNo: a1, type: "이자", name: "예금 이자", amount: 1820, after: 1302500, status: "완료", txNo: "TX-20261124-000877", at: DateTime( 2026, 11, 24, 10, 5 ) ),
    ];
  }

  // 5. 거래 ( 동결된 뒤 , 12:31 까지 )
  static Deal pendingDeal() {
    return Deal( accountNo: a1, type: "입금", name: "입금", amount: 100000, status: "처리중", requestNo: "RQ-20261126-0102", at: DateTime( 2026, 11, 26, 12, 30 ) );
  }
  static Deal rejectedDeal() {
    return Deal( accountNo: a1, type: "이체출금", name: "최우진", otherNo: blockedNo, amount: -2980000, status: "거절", requestNo: "RQ-20261126-0094", at: DateTime( 2026, 11, 26, 10, 15 ), reason: "이상거래 확인 필요" );
  }
  static Deal secondIn() {
    return Deal( accountNo: a1, type: "입금", name: "정**", otherNo: "3333-08-1209441", amount: 1500000, after: 4234500, status: "완료", txNo: "TX-20261126-005120", at: DateTime( 2026, 11, 26, 10, 9 ) );
  }
  static Deal firstIn() {
    return Deal( accountNo: a1, type: "입금", name: "최**", otherNo: "3333-02-7713504", amount: 1500000, after: 2734500, status: "완료", txNo: "TX-20261126-005003", at: DateTime( 2026, 11, 26, 10, 2 ) );
  }
  static Deal sentDeal() {
    return Deal( accountNo: a1, type: "이체출금", name: "김민지", otherNo: "110-310-774521", amount: -50000, after: 1234500, status: "완료", txNo: "TX-20261126-004812", requestNo: "RQ-20261126-0091", at: DateTime( 2026, 11, 26, 9, 40 ) );
  }
  static List<Deal> afterDeals() {
    return [ pendingDeal(), rejectedDeal(), secondIn(), firstIn(), sentDeal(), ...beforeDeals() ];
  }

  // 6. 받는 계좌 ( 예시로 있는 계좌 )
  static List<Receiver> receivers = [
    Receiver( "110-310-774521", "김민지" ),
    Receiver( "110-998-120455", "박서준" ),
    Receiver( blockedNo, "최우진" ),
  ];

  // 7. 동결
  static Freeze freeze = Freeze(
    no: "FR-20261126-0001",
    caseNo: "CA-20261126-0007",
    accountNo: a1,
    at: DateTime( 2026, 11, 26, 10, 31 ),
    deadline: DateTime( 2026, 12, 3 ),
    deals: [ firstIn(), secondIn(), rejectedDeal() ],
  );

  // 8. 소명 진행 ( 아직 내지 않았을 때 , 확인 중 )
  static Explain notYet() {
    return Explain(
      no: "",
      status: "제출전",
      fileCount: 0,
      steps: [
        ExplainStep( "done", "계좌 일시 제한", "11.26 10:31" ),
        ExplainStep( "now", "소명서류 제출", "2026.12.03까지" ),
        ExplainStep( "wait", "담당 직원 서류 확인", "대기" ),
        ExplainStep( "wait", "팀장 결재", "대기" ),
        ExplainStep( "wait", "결과 안내", "제한 해제 또는 유지" ),
      ],
    );
  }
  static Explain checking( String no, int fileCount ) {
    return Explain(
      no: no,
      status: "확인중",
      fileCount: fileCount,
      steps: [
        ExplainStep( "done", "계좌 일시 제한", "11.26 10:31" ),
        ExplainStep( "done", "소명서류 제출", "11.26 14:20 · 서류 $fileCount개" ),
        ExplainStep( "now", "담당 직원 서류 확인", "진행 중" ),
        ExplainStep( "wait", "팀장 결재", "대기" ),
        ExplainStep( "wait", "결과 안내", "제한 해제 또는 유지" ),
      ],
    );
  }

  // 9. 소명 진행 ( 거부 )
  static Explain refused( String no, int fileCount ) {
    return Explain(
      no: no,
      status: "거부",
      fileCount: fileCount,
      reasons: [ "입금 2건 중 1건만 설명됐어요", "렌즈 구매 증빙이 없어요" ],
      reasonShort: "렌즈 구매 증빙 없음 외 1건",
      steps: [
        ExplainStep( "done", "계좌 일시 제한", "11.26 10:31" ),
        ExplainStep( "done", "소명서류 제출", "11.26 14:20 · 서류 $fileCount개" ),
        ExplainStep( "done", "담당 직원 서류 확인", "11.26 14:55" ),
        ExplainStep( "done", "팀장 결재", "11.26 16:10 · 동결 유지" ),
        ExplainStep( "no", "결과 안내", "거부 · 재소명 가능" ),
      ],
    );
  }

  // 10. 파일 첨부를 누를 때마다 하나씩 붙는 예시 파일
  static List<AttachFile> files = [
    AttachFile( "중고거래_대화내역.png", "1.2MB" ),
    AttachFile( "판매글_캡처.jpg", "840KB" ),
    AttachFile( "계좌_입금내역.pdf", "310KB" ),
    AttachFile( "택배_발송내역.jpg", "520KB" ),
    AttachFile( "대화_추가내역.png", "760KB" ),
  ];
  static List<AttachFile> moreFiles = [
    AttachFile( "렌즈_구매내역.pdf", "512KB" ),
    AttachFile( "판매글_캡처.jpg", "840KB" ),
    AttachFile( "계좌_입금내역.pdf", "310KB" ),
    AttachFile( "택배_발송내역.jpg", "520KB" ),
    AttachFile( "대화_추가내역.png", "760KB" ),
  ];

  // 11. 동결된 뒤의 상태로 바꾸기
  static void toFrozen() {
    now = DateTime( 2026, 11, 26, 12, 31 );
    balanceAt = DateTime( 2026, 11, 26, 12, 31 );
    accounts = makeAccounts( 4234500, true );
    deals = afterDeals();
  }

  // 12. 처음 상태로 되돌리기
  static void reset() {
    now = DateTime( 2026, 11, 26, 9, 40 );
    balanceAt = DateTime( 2026, 11, 26, 9, 30 );
    accounts = makeAccounts( 1284500, false );
    deals = beforeDeals();
    count = 0;
    readCount = 0;
    explain = checking( "EX-20261126-0031", 2 );
  }

  // 13. 서버 대신 거래 처리하기 ( 입금 , 출금 , 이체 )
  static Deal send( Deal deal, Account account ) {
    // 13-1. 이상거래로 거절되는 예시 : 그 뒤로 계좌가 동결된다
    if( deal.otherNo == blockedNo ){
      toFrozen();
      return deal.copy( status: "거절", reason: "이상거래 확인 필요" );
    }
    // 13-2. 잔액이 모자라면 거절
    if( account.balance! + deal.amount < 0 ){ return deal.copy( status: "거절", reason: "잔액 부족" ); }
    // 13-3. 잔액을 바꾸고 거래를 남긴다
    count++;
    account.balance = account.balance! + deal.amount;
    balanceAt = now;
    final String day = dayText( now ).replaceAll( ".", "" );
    final Deal done = deal.copy( status: "완료", after: account.balance, txNo: "TX-$day-${count.toString().padLeft( 6, "0" )}" );
    deals.insert( 0, done );
    return done;
  }
}
