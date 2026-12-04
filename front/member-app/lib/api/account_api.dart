import "../data/models.dart";
import "../data/sample.dart";
import "client.dart";

// 통장 , 거래 내역 , 계좌 개설
// 조회 API 의 주소와 답 모양은 팀이 정하기 전이라 [경로 미정] 으로 두었다
// 정해지면 주소를 채우고 , 받은 data 를 models.dart 의 클래스로 바꿔서 돌려준다
class AccountApi {

  String exampleName = "";      // 예시 상태에서 정보 확인에 적은 이름 ( 신분증 예시가 이 이름으로 읽힌다 )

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

  // 7. 정보 확인 ( M12-1 ) , 적은 이름과 휴대폰 번호가 로그인한 회원과 같은지 묻는다
  //    다르면 서버1 이 오류 { code , message } 를 보낸다 ( 예시 상태에서는 묻지 않고 넘어가며 , 신분증 예시에 쓰려고 이름만 기억한다 )
  Future<void> checkMember( String name, String phone ) async {
    if( isExample ){
      exampleName = name;
      return;
    }
    await client.post( "[경로 미정]", { "name": name, "phone": phone } );
  }

  // 8. 신분증 읽기 ( M13 ) , 사진을 서버1 에 보내면 서버3 이 글자를 읽고 회원 정보와 맞는지 본 값을 돌려준다
  //    받을 값 : 신분증 종류 ( 주민등록증 , 운전면허증 ) , 이름 , 생년월일 , 주민등록번호 앞 7자리 , 발급일자 ( 운전면허증 ) , 가입 정보와 같은지
  //    예시 상태에서는 사진을 보내지 않고 , 정보 확인에 적은 이름의 주민등록증을 읽었다고 본다 ( 어떤 이름을 적어도 넘어간다 )
  Future<IdCard> readIdCard( String photo ) async {
    if( isExample ){
      final String name = exampleName.isEmpty ? Sample.memberName : exampleName;
      return IdCard( type: "주민등록증", name: name, birth: Sample.birth, rrn: Sample.rrn );
    }
    final dynamic data = await client.upload( "[경로 미정]", { "photo": photo } );
    return data;
  }

  // 9. 얼굴 사진 보내기 ( M15 ) , 서버1 이 받아서 보관한다
  Future<void> sendFace( String photo ) async {
    if( isExample ){ return; }
    await client.upload( "[경로 미정]", { "photo": photo } );
  }

  // 10. 계좌 개설 ( M16 계좌 비밀번호를 두 번 같게 넣으면 ) , 새 계좌번호를 돌려받는다
  //     예시 상태에서는 새 번호를 지어 내 통장 목록 끝에 잔액 0원으로 더한다 ( 홈으로 가면 한 줄 더 보인다 )
  Future<String> openAccount( OpenForm form ) async {
    if( isExample ){
      final int next = Sample.accounts.length + 1;
      final String no = "110-702-${ 118250 + next }";
      Sample.accounts.add( Account( id: next, no: no, name: "입출금 통장", balance: 0 ) );
      return no;
    }
    final dynamic data = await client.post( "[경로 미정]", { } );
    return data;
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
