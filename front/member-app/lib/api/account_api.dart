import "../data/models.dart";
import "../data/sample.dart";
import "client.dart";

// 통장 , 거래 내역 , 계좌 개설
// 조회 API 의 주소와 답 모양은 팀이 정하기 전이라 [경로 미정] 으로 두었다
// 정해지면 주소를 채우고 , 받은 data 를 models.dart 의 클래스로 바꿔서 돌려준다
class AccountApi {

  // 1. 내 통장 목록 ( M19 , M20 , M30 , M41 , M42 )
  Future<List<Account>> readAccounts() async {
    if( isExample ){ return Sample.accounts; }
    final dynamic data = await client.get( "[경로 미정]" );
    return data;
  }

  // 2. 잔액 기준 시각
  DateTime balanceAt() {
    return isExample ? Sample.balanceAt : DateTime.now();
  }

  // 3. 거래 내역 ( M19 , M20 , M21 ) , type : 전체 입금 출금 이체입금 이체출금 , page : 0 부터
  Future<List<Deal>> readDeals( String accountNo, String type, int page, int size ) async {
    if( isExample ){
      // 3-1. 통장과 거래 구분이 맞는 것만
      final List<Deal> all = Sample.deals.where( ( deal ) {
        return deal.accountNo == accountNo && ( type == "전체" || deal.type == type );
      } ).toList();
      // 3-2. 한 쪽만큼 건너뛰고 size 개
      return all.skip( page * size ).take( size ).toList();
    }
    final dynamic data = await client.get( "[경로 미정]" );
    return data;
  }

  // 4. 받는 계좌 이름 찾기 ( M31 ) , 없으면 null
  Future<Receiver?> findReceiver( String no ) async {
    if( isExample ){
      for( final Receiver row in Sample.receivers ){
        if( row.no.replaceAll( "-", "" ) == no.replaceAll( "-", "" ) ){ return row; }      // 줄표는 빼고 비교
      }
      return null;
    }
    final dynamic data = await client.get( "[경로 미정]" );
    return data;
  }

  // 5. 최근 보낸 계좌 ( M31 )
  Future<List<Receiver>> readRecent() async {
    if( isExample ){ return Sample.receivers.take( 2 ).toList(); }
    final dynamic data = await client.get( "[경로 미정]" );
    return data;
  }

  // 6. 동결 정보 ( M39 , M41 , M42 , M43 )
  Future<Freeze> readFreeze() async {
    if( isExample ){ return Sample.freeze; }
    final dynamic data = await client.get( "[경로 미정]" );
    return data;
  }

  // 7. 신분증 읽기 ( M13 ) : POST /api/customer/id-cards ( 사진 칸 image , 종류 칸 idType ) → { name , birthDate , issueDate }
  //    서버1 이 구글로 글자를 읽고 주민등록번호 뒷자리를 가린 사진을 10분 보관한다 ( 주민등록번호는 돌려주지 않는다 )
  //    오류 : TEXT_NOT_FOUND , NUMBER_NOT_FOUND ( 다시 찍기 ) , IMAGE_WRONG , FILE_TOO_BIG , READ_FAILED
  Future<IdCard> readIdCard( String photo, String idType ) async {
    final String type = idType == "DRIVER" ? "운전면허증" : "주민등록증";
    if( joinExample ){
      return IdCard( type: type, name: Sample.memberName, birth: Sample.birth, issued: idType == "DRIVER" ? "2019.07.22" : "" );
    }
    final dynamic data = await client.upload( "/api/customer/id-cards", "image", photo, { "idType": idType } );
    return IdCard(
      type: type,
      name: ( data["name"] ?? "" ).toString(),
      birth: dotDate( data["birthDate"] ),
      issued: dotDate( data["issueDate"] ),
    );
  }

  // 서버의 날짜 1990-05-14 를 화면 모양 1990.05.14 로 ( 없으면 빈칸 )
  String dotDate( dynamic text ) {
    return text == null ? "" : text.toString().replaceAll( "-", "." );
  }

  // 8. 신분증 확인 ( M14 맞아요 ) : POST /api/customer/id-cards/confirm → 204
  //    서버2 가 읽은 이름 , 생년월일이 가입한 회원과 같은지 본다
  //    오류 : READ_NOT_FOUND ( 10분 지남 , 다시 찍기 ) , NOT_SAME_PERSON , LEDGER_DOWN
  Future<void> confirmIdCard() async {
    if( joinExample ){ return; }
    await client.post( "/api/customer/id-cards/confirm" );
  }

  // 9. 얼굴 확인 ( M15 ) : POST /api/customer/id-cards/face ( 사진 칸 image ) → 204
  //    서버1 이 신분증 사진과 셀카를 비교한다 ( 셀카는 저장하지 않고 점수만 남긴다 )
  //    오류 : FACE_NOT_FOUND , FACE_NOT_SAME , FACE_TRY_OVER ( 1시간에 5번 ) , FACE_FAILED
  Future<void> sendFace( String photo ) async {
    if( joinExample ){ return; }
    await client.upload( "/api/customer/id-cards/face", "image", photo );
  }

  // 10. 계좌 개설 ( M16 계좌 비밀번호 , M17 간편비밀번호 ) : POST /api/customer/accounts { pin , accountPassword }
  //     → 201 { accountNo , balance } : 바로 만들어짐 → 계좌번호를 돌려준다
  //     → 202 { requestId }           : 원장 서버가 늦어서 접수만 됨 → null 을 돌려준다 ( M18-1 접수 화면에서 checkOpen 으로 묻는다 )
  //     오류 : PIN_MISMATCH , PIN_LOCKED , IDCARD_NOT_DONE , FACE_NOT_DONE ( 10분 지남 , 처음부터 ) , PHOTO_SAVE_FAILED , LEDGER_DOWN
  //            OPEN_IN_PROGRESS ( 409 , 앞서 접수한 개설이 아직 처리 중 )
  //     예시 상태에서는 새 번호를 지어 내 통장 목록 끝에 잔액 0원으로 더한다 ( 홈으로 가면 한 줄 더 보인다 )
  Future<String?> openAccount( OpenForm form ) async {
    if( joinExample ){
      final int next = Sample.accounts.length + 1;
      final String no = "110-702-${ 118250 + next }";
      Sample.accounts.add( Account( id: next, no: no, name: "입출금 통장", balance: 0 ) );
      return no;
    }
    final dynamic data = await client.post( "/api/customer/accounts", { "pin": form.pin, "accountPassword": form.password } );
    return data["accountNo"]?.toString();             // 202 면 계좌번호 칸이 비어 있다
  }

  // 10-1. 접수한 계좌 개설 확인 ( M18-1 ) : GET /api/customer/accounts/open
  //       → 201 { accountNo } : 다 만들어짐 → 계좌번호 , 202 : 아직 만드는 중 → null
  //       오류 : OPEN_NOT_FOUND ( 404 , 확인할 개설이 없음 ) , LEDGER_BAD_ANSWER · LEDGER_DOWN ( 개설 실패 , 다시 신청 )
  Future<String?> checkOpen() async {
    if( joinExample ){ return null; }
    final dynamic data = await client.get( "/api/customer/accounts/open" );
    return data["accountNo"]?.toString();
  }

  // 11. 계좌 비밀번호 확인 ( M24-1 입금 , M27-1 출금 , M33-1 이체 ) , 틀리면 서버1 이 오류 { code , message } 를 보낸다
  //     확인하는 방식은 팀에서 협의 중 ( 따로 묻는 대신 입금 , 출금 , 이체 요청에 같이 보낼 수도 있다 )
  //     예시 상태에서는 0000 만 틀렸다고 본다 ( 같은 숫자 반복이라 계좌 비밀번호로 정할 수 없는 번호 )
  Future<void> checkPassword( Account account, String password ) async {
    if( isExample ){
      if( password == "0000" ){ throw ApiError( "WRONG_PASSWORD", "계좌 비밀번호가 맞지 않아요. 다시 입력해 주세요." ); }
      return;
    }
    await client.post( "[경로 미정]", { "accountId": account.id, "password": password } );
  }
}

final AccountApi accountApi = AccountApi();
