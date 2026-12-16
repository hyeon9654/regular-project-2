import "../../api/client.dart";
import "../../api/member_api.dart";
import "../../common/buttons.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/parts.dart";
import "../../common/ui.dart";
import "my_info_edit.dart";

// 내 정보 보기 ( 홈 머리의 "내 정보" 에서 연다 )
//   서버2 원장의 최신 판을 보여 주고 , 이메일 · 주소를 바꾸는 화면으로 간다
class MyInfoScreen extends StatefulWidget {
  const MyInfoScreen( { super.key } );

  @override
  State<MyInfoScreen> createState() { return _MyInfoScreenState(); }
}

class _MyInfoScreenState extends State<MyInfoScreen> {

  MyInfo? info;            // 불러오기 전에는 null
  String error = "";

  // 1. 화면이 열리면 불러오기
  @override
  void initState() {
    super.initState();
    load();
  }

  // 2. 내 정보 불러오기
  Future<void> load() async {
    try {
      final MyInfo result = await memberApi.readMyInfo();
      if( !mounted ){ return; }
      setState( () {
        info = result;
        error = "";
      } );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () { error = e.message; } );
    }
  }

  // 3. 수정 화면에 갔다가 돌아오면 다시 불러온다 ( 바뀐 값을 보여 주려고 )
  Future<void> onEdit() async {
    await Go.to( context, MyInfoEditScreen( info: info! ) );
    if( !mounted ){ return; }
    load();
  }

  // 01012345678 → 010-1234-5678
  String phoneText( String phone ) {
    if( phone.length == 11 ){ return "${ phone.substring( 0, 3 ) }-${ phone.substring( 3, 7 ) }-${ phone.substring( 7 ) }"; }
    if( phone.length == 10 ){ return "${ phone.substring( 0, 3 ) }-${ phone.substring( 3, 6 ) }-${ phone.substring( 6 ) }"; }
    return phone;
  }

  @override
  Widget build( BuildContext context ) {
    final MyInfo? now = info;
    return AppScreen(
      header: const AppHeader( "내 정보" ),
      body: AppBody(
        children: [
          if( error.isNotEmpty ) errorText( error ),
          if( error.isNotEmpty ) AppButton( "다시 불러오기", kind: "line", onTap: load ),
          if( now != null )
            InfoList( [
              InfoRow( "이름", now.name ),
              InfoRow( "회원 코드", now.memberNo ),
              InfoRow( "연락처", phoneText( now.phone ) ),
              InfoRow( "이메일", now.email.isEmpty ? "없음" : now.email ),
              InfoRow( "주소", now.address ),
            ] ),
          if( now != null ) noteText( "이름은 바꿀 수 없어요. 연락처 변경은 준비 중이에요." ),
        ],
      ),
      footer: AppFooter( children: [ AppButton( "이메일·주소 바꾸기", onTap: now == null ? null : onEdit ) ] ),
    );
  }
}
