import "dart:typed_data";
import "../common/format.dart";

// 앱에서 쓰는 값의 모양 ( 클래스 ) 모음

// 1. 통장
class Account {
  final int id;             // 원장의 계좌 번호 값 ( 서버에 보낼 때 accountId )
  final String no;          // 계좌번호
  final String name;        // 통장 이름
  int? balance;             // null은 잔액 미확인 (0원과 구분)
  bool frozen;              // 동결이면 true
  final bool freezeStatusKnown;
  String get freezeStatus => !freezeStatusKnown ? "미확인" : frozen ? "동결" : "정상";
  final bool readOnly;
  CopyBalance? copyBalance;
  bool balanceFromLedger = false;
  DateTime? ledgerBalanceAt;
  String balanceState = "조회 전";
  String balanceError = "";

  Account( { required this.id, required this.no, required this.name, required this.balance,
    bool? frozen, this.readOnly = false } )
      : frozen = frozen ?? false, freezeStatusKnown = frozen != null || !readOnly;

  String get balanceText => balance == null ? balanceState : won(balance!);
  String get copyNotice {
    if (!readOnly) return "";
    if (balanceFromLedger) return "DB2 원장 잔액 · DB1 사본 없음";
    if (copyBalance == null) {
      return "DB1 사본 잔액 · $balanceState${balanceError.isEmpty ? '' : ' · $balanceError'}";
    }
    return "DB1 사본 · ${copyBalance!.occurredAt} 기준\n사본 저장 ${copyBalance!.copiedAt}\n최신 잔액·출금 가능 금액을 보장하지 않습니다";
  }
}

class CopyBalance {
  final int accountId, entryId, balanceAfter;
  final String txNo, source;
  final DateTime occurredAt, copiedAt;
  CopyBalance({required this.accountId, required this.entryId, required this.balanceAfter,
    required this.txNo, required this.occurredAt, required this.copiedAt, required this.source});
}

// 2. 거래 한 건 ( 목록 , 상세 , 결과 화면에서 함께 쓴다 )
class Deal {
  final int? accountId;
  final String? ownerId;
  final DateTime? createdAt, processedAt;
  final String queryWarning;
  final bool fromLedger;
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
    this.accountId,
    this.ownerId,
    this.createdAt,
    this.processedAt,
    this.queryWarning = "",
    this.fromLedger = false,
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
  Deal copy( { String? status, int? after, String? txNo, String? reason,
    DateTime? at, DateTime? createdAt, DateTime? processedAt, String? queryWarning } ) {
    return Deal(
      accountId: accountId,
      ownerId: ownerId,
      createdAt: createdAt ?? this.createdAt,
      processedAt: processedAt ?? this.processedAt,
      queryWarning: queryWarning ?? this.queryWarning,
      fromLedger: fromLedger,
      accountNo: accountNo,
      type: type,
      name: name,
      otherNo: otherNo,
      amount: amount,
      after: after ?? this.after,
      status: status ?? this.status,
      txNo: txNo ?? this.txNo,
      requestNo: requestNo,
      at: at ?? this.at,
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
  final Uint8List? bytes;

  AttachFile( this.name, this.size, { this.bytes } );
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
  String email = "";            // 안 적으면 빈칸
  String address = "";          // 주소
  String phone = "";            // 01012345678
  String pin = "";              // 간편비밀번호
}

// 10. 계좌 개설할 때 화면을 넘어가며 모으는 값
class OpenForm {
  String idType = "RESIDENT";   // 찍을 신분증 종류 ( RESIDENT 주민등록증 , DRIVER 운전면허증 , 서버1 이 받는 값 )
  IdCard? card;                 // 신분증에서 읽은 값
  String password = "";         // 계좌 비밀번호 ( 4자리 )
  String pin = "";              // 간편비밀번호 ( 개설할 때 본인 확인 )
}

// 11. 신분증에서 읽은 값 ( 읽지 못한 칸은 빈칸 , 주민등록번호는 서버가 돌려주지 않는다 )
class IdCard {
  final String type;            // 주민등록증 , 운전면허증
  final String name;
  final String birth;           // 1990.05.14
  final String issued;          // 발급일자 ( 2019.07.22 )

  IdCard( { required this.type, required this.name, required this.birth, this.issued = "" } );
}
