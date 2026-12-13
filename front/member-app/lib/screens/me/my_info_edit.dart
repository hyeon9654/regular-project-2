import "package:flutter/foundation.dart";
import "../../api/member_api.dart";
import "../../common/address_search.dart";
import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "my_info_pin.dart";

// 이메일 · 주소 바꾸기
//   지금 값을 채워 두고 , 바꾼 뒤 "다음" 을 누르면 간편비밀번호로 본인 확인을 한다
//   주소는 휴대폰이면 카카오 우편번호 검색으로 새로 고르고 ( 고르지 않으면 지금 주소 그대로 ) , 웹 ( 크롬 ) 은 직접 고친다
class MyInfoEditScreen extends StatefulWidget {
  final MyInfo info;

  const MyInfoEditScreen( { super.key, required this.info } );

  @override
  State<MyInfoEditScreen> createState() { return _MyInfoEditScreenState(); }
}

class _MyInfoEditScreenState extends State<MyInfoEditScreen> {

  final TextEditingController email = TextEditingController();
  final TextEditingController address = TextEditingController();    // 휴대폰 : 상세 주소 ( 검색한 뒤 ) , 웹 : 주소 전체
  String road = "";          // 새로 검색한 도로명주소 ( 빈칸이면 지금 주소를 그대로 쓴다 )
  String emailError = "";
  String addressError = "";

  // 1. 지금 값 채우기
  @override
  void initState() {
    super.initState();
    email.text = widget.info.email;
    if( kIsWeb ){ address.text = widget.info.address; }
  }

  @override
  void dispose() {
    email.dispose();
    address.dispose();
    super.dispose();
  }

  // 2. 주소 검색 : 고른 주소를 받으면 상세 주소는 비운다
  Future<void> onSearch() async {
    final String? picked = await AddressSearchScreen.open( context );
    if( !mounted || picked == null || picked.isEmpty ){ return; }
    setState( () {
      road = picked;
      address.clear();
      addressError = "";
    } );
  }

  // 3. 서버에 보낼 주소
  String fullAddress() {
    if( kIsWeb ){ return address.text.trim(); }
    if( road.isEmpty ){ return widget.info.address; }               // 검색하지 않았으면 지금 주소 그대로
    return "$road ${ address.text.trim() }".trim();
  }

  // 4. 다음 : 모양을 보고 , 바뀐 게 있으면 간편비밀번호 화면으로
  Future<void> onNext() async {
    final String newEmail = email.text.trim();
    final String newAddress = fullAddress();
    // 4-1. 모양 확인 ( 서버와 같은 기준 : 이메일 100자 , 주소 200자 )
    setState( () {
      emailError = newEmail.isEmpty || ( newEmail.contains( "@" ) && newEmail.length <= 100 ) ? "" : "이메일을 다시 확인해 주세요";
      addressError = newAddress.isEmpty ? "주소를 입력해 주세요" : newAddress.length > 200 ? "주소가 너무 길어요" : "";
    } );
    if( emailError.isNotEmpty || addressError.isNotEmpty ){ return; }
    // 4-2. 바뀐 게 없으면 보내지 않는다
    if( newEmail == widget.info.email && newAddress == widget.info.address ){
      setState( () { addressError = "바뀐 내용이 없어요"; } );
      return;
    }
    // 4-3. 간편비밀번호 화면 : 바꾸기에 성공하면 true 를 돌려받고 이 화면도 닫는다
    final bool? done = await Navigator.push<bool>( context, MaterialPageRoute<bool>( builder: ( context ) {
      return MyInfoPinScreen( email: newEmail, address: newAddress );
    } ) );
    if( !mounted || done != true ){ return; }
    Navigator.pop( context );
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "이메일·주소 바꾸기" ),
      body: AppBody(
        children: [
          question( "바꿀 내용을 입력해 주세요" ),
          AppField(
            label: "이메일 (선택)",
            controller: email,
            error: emailError,
            help: "비우면 이메일을 지워요",
            keyboard: TextInputType.emailAddress,
            onChanged: () { setState( () { emailError = ""; } ); },
          ),
          // 주소 : 휴대폰은 카카오 우편번호 검색 + 상세 주소 , 웹은 직접 입력
          if( kIsWeb )
            AppField( label: "주소", controller: address, error: addressError, onChanged: () { setState( () { addressError = ""; } ); } )
          else
            Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              spacing: 6,
              children: [
                Text( "주소", style: font( 13, color: AppColors.sub ) ),
                Text( road.isEmpty ? widget.info.address : road, style: font( 16 ) ),
                AppButton( road.isEmpty ? "새 주소 검색" : "다시 검색", kind: "line", onTap: onSearch ),
                if( addressError.isNotEmpty ) errorText( addressError ),
              ],
            ),
          if( !kIsWeb && road.isNotEmpty )
            AppField( label: "상세 주소 (선택)", controller: address, help: "동 · 호수를 적어 주세요" ),
        ],
      ),
      footer: AppFooter( children: [ AppButton( "다음", onTap: onNext ) ] ),
    );
  }
}
