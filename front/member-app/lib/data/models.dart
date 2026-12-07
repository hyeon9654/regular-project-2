import "../common/format.dart";

// 앱에서 쓰는 값의 모양 ( 클래스 ) 모음

// 1. 통장
class Account {
  final int id;             // 원장의 계좌 번호 값 ( 서버에 보낼 때 accountId )
  final String no;          // 계좌번호
  final String name;        // 통장 이름
  int balance;              // 잔액
  bool frozen;              // 동결이면 true

  Account( { required this.id, required this.no, required this.name, required this.balance, this.frozen = false } );
}

// 2. 거래 한 건 ( 목록 , 상세 , 결과 화면에서 함께 쓴다 )
class Deal {
  final String accountNo;       // 내 계좌번호
  final String type;            // 입금 , 출금 , 이체입금 , 이체출금 , 이자
  final String name;            // 목록에 보일 이름
  final String otherNo;         // 상대 계좌번호 ( 없으면 빈칸 )
  final int amount;             // 들어온 돈은 + , 나간 돈은 -
  final int? after;             // 거래 후 잔액 ( 모르면 null )
  final String status;          // 처리중 , 완료 , 거절
  final String txNo;            // 거래번호 ( 완료된 거래 )
  final String requestNo;       // 요청번호 ( 앱에서 보낸 거래 )
  final DateTime at;            // 거래 또는 요청 일시
  final String reason;          // 거절 이유

  Deal( {
    required this.accountNo,
    required this.type,
    required this.name,
    this.otherNo = "",
    required this.amount,
    this.after,
    required this.status,
    this.txNo = "",
    this.requestNo = "",
    required this.at,
    this.reason = "",
  } );

  // 결과가 나오면 바뀌는 값만 바꾼 새 거래 만들기
  Deal copy( { String? status, int? after, String? txNo, String? reason } ) {
    return Deal(
      accountNo: accountNo,
      type: type,
      name: name,
      otherNo: otherNo,
      amount: amount,
      after: after ?? this.after,
      status: status ?? this.status,
      txNo: txNo ?? this.txNo,
      requestNo: requestNo,
      at: at,
      reason: reason ?? this.reason,
    );
  }

  // 화면에 보일 금액 ( 부호 없이 )
  String get money { return won( amount.abs() ); }

  // 결과 화면의 거래 후 잔액
  String get afterText { return after == null ? "-" : won( after! ); }

  // 홈과 계좌 상세의 잔액 글
  String get shortAfter { return after == null ? longAfter : "잔액 ${won( after! )}"; }

  // 거래 내역의 잔액 글
  String get longAfter {
    if( status == "처리중" ){ return "거래 후 잔액 확인 중"; }
    if( status == "거절" ){ return "잔액 변동 없음"; }
    return "거래 후 잔액 $afterText";
  }

  // 거래 내역에 보일 번호 ( 완료면 거래번호 , 아니면 요청번호 )
  String get showNo { return txNo.isEmpty ? requestNo : txNo; }
}

// 3. 받는 사람
class Receiver {
  final String no;          // 계좌번호
  final String name;        // 이름

  Receiver( this.no, this.name );
}

// 4. 계좌 동결 ( 정지 안내 , 계좌 상태 확인 )
class Freeze {
  final String no;              // 동결번호
  final String caseNo;          // 사건번호
  final String accountNo;       // 동결된 계좌
  final DateTime at;            // 제한 일시
  final DateTime deadline;      // 소명 제출 기한
  final List<Deal> deals;       // 확인이 필요한 거래

  Freeze( { required this.no, required this.caseNo, required this.accountNo, required this.at, required this.deadline, required this.deals } );
}

// 5. 첨부 파일
class AttachFile {
  final String name;
  final String size;

  AttachFile( this.name, this.size );
}

// 6. 소명서류 낼 때 적는 값
class ExplainForm {
  String relation = "";                    // 거래 상대와의 관계
  String text = "";                        // 거래 경위 또는 추가 설명
  List<AttachFile> files = [ ];            // 증빙 서류
  bool agreed = false;                     // 사실 확인 체크
}

// 7. 소명 진행 단계
class ExplainStep {
  final String kind;        // done 끝남 , now 진행 중 , wait 대기 , no 거부
  final String title;
  final String text;

  ExplainStep( this.kind, this.title, this.text );
}

// 8. 소명 진행 상태
class Explain {
  final String no;                     // 소명 접수번호
  final String status;                 // 제출전 , 확인중 , 거부
  final int fileCount;                 // 낸 서류 개수
  final List<String> reasons;          // 거부 사유
  final String reasonShort;            // 거부 사유를 한 줄로 줄인 글
  final List<ExplainStep> steps;       // 진행 단계

  Explain( {
    required this.no,
    required this.status,
    required this.fileCount,
    this.reasons = const [ ],
    this.reasonShort = "",
    required this.steps,
  } );
}

// 9. 회원가입할 때 화면을 넘어가며 모으는 값
class SignupForm {
  bool marketing = false;       // 마케팅 수신 동의
  String name = "";
  String birth = "";            // 1990.05.14
  String email = "";
  String loginId = "";
  String password = "";
  String phone = "";            // 01012345678
  String pin = "";              // 간편비밀번호
}

// 10. 계좌 개설할 때 화면을 넘어가며 모으는 값
class OpenForm {
  String name = "";             // 정보 확인에서 적은 이름
  String phone = "";            // 정보 확인에서 적은 휴대폰 번호 ( 01012345678 )
  IdCard? card;                 // 신분증에서 읽은 값
  String idPhoto = "";          // 신분증 사진 파일 ( 휴대폰 안의 위치 )
  String facePhoto = "";        // 얼굴 사진 파일 ( 휴대폰 안의 위치 )
  String password = "";         // 계좌 비밀번호
}

// 11. 신분증에서 읽은 값 ( 읽지 못한 칸은 빈칸 )
class IdCard {
  final String type;            // 주민등록증 , 운전면허증 ( 신분증 글자를 보고 정한다 )
  final String name;
  final String birth;           // 1990.05.14
  final String rrn;             // 주민등록번호는 앞 6자리와 뒷자리 첫 숫자만 ( 900514-1****** )
  final String issued;          // 발급일자 ( 운전면허증만 , 2019.07.22 )
  final bool same;              // 서버1 이 가입 정보와 같다고 보면 true

  IdCard( { required this.type, required this.name, required this.birth, required this.rrn, this.issued = "", this.same = true } );
}
