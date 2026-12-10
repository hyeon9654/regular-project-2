import "package:flutter/foundation.dart";
import "../../common/address_search.dart";
import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "signup_phone.dart";

// M5 회원가입 2/6 기본 정보 ( 서버1 에 아이디 , 비밀번호가 없어서 M6 화면은 뺐다 )
class SignupInfoScreen extends StatefulWidget {
  final SignupForm form;

  const SignupInfoScreen( { super.key, required this.form } );

  @override
  State<SignupInfoScreen> createState() { return _SignupInfoScreenState(); }
}

class _SignupInfoScreenState extends State<SignupInfoScreen> {

  final TextEditingController name = TextEditingController();
  final TextEditingController birth = TextEditingController();
  final TextEditingController email = TextEditingController();
  final TextEditingController address = TextEditingController();    // 상세 주소 ( 동 · 호수 ) , 웹에서는 주소 전체
  String road = "";        // 카카오 우편번호 검색에서 고른 도로명주소 ( 웹에서는 쓰지 않는다 )
  String nameError = "";
  String birthError = "";
  String emailError = "";
  String addressError = "";

  @override
  void dispose() {
    name.dispose();
    birth.dispose();
    email.dispose();
    address.dispose();
    super.dispose();
  }

  // 다음
  void onNext() {
    // 1. 빈칸과 모양 확인 ( 이메일은 적었을 때만 )
    setState( () {
      nameError = name.text.trim().isEmpty ? "이름을 입력해 주세요" : "";
      birthError = isDate( birth.text ) ? "" : "생년월일 8자리를 입력해 주세요";
      emailError = email.text.isEmpty || email.text.contains( "@" ) ? "" : "이메일을 다시 확인해 주세요";
      addressError = fullAddress().isEmpty ? ( kIsWeb ? "주소를 입력해 주세요" : "주소를 검색해 주세요" ) : "";
    } );
    if( nameError.isNotEmpty || birthError.isNotEmpty || emailError.isNotEmpty || addressError.isNotEmpty ){ return; }
    // 2. 값을 모으고 다음 화면으로
    widget.form.name = name.text.trim();
    widget.form.birth = birth.text;
    widget.form.email = email.text.trim();
    widget.form.address = fullAddress();
    Go.to( context, SignupPhoneScreen( form: widget.form ) );
  }

  // 주소 검색 : 카카오 우편번호 검색 화면을 열고 , 고른 주소를 받는다 ( 다시 검색하면 상세 주소는 비운다 )
  Future<void> onSearch() async {
    final String? picked = await AddressSearchScreen.open( context );
    if( !mounted || picked == null || picked.isEmpty ){ return; }
    setState( () {
      road = picked;
      address.clear();
      addressError = "";
    } );
  }

  // 서버에 보낼 주소 : 고른 도로명주소 + 상세 주소 ( 웹은 적은 그대로 , 검색하지 않았으면 빈칸 )
  String fullAddress() {
    if( kIsWeb ){ return address.text.trim(); }
    if( road.isEmpty ){ return ""; }
    return "$road ${address.text.trim()}".trim();
  }

  // 1990.05.14 모양이고 실제로 있는 날인지 ( 2월 30일처럼 없는 날이면 달이 넘어가서 달라진다 )
  bool isDate( String text ) {
    if( text.length != 10 ){ return false; }
    final int year = int.parse( text.substring( 0, 4 ) );
    final int month = int.parse( text.substring( 5, 7 ) );
    final int day = int.parse( text.substring( 8, 10 ) );
    final DateTime date = DateTime( year, month, day );
    return date.month == month && date.day == day && date.isBefore( DateTime.now() );
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "회원가입", step: "2 / 6" ),
      body: AppBody(
        children: [
          question( "기본 정보를 입력해 주세요" ),
          AppField( label: "이름", controller: name, error: nameError, next: true, onChanged: () { setState( () { nameError = ""; } ); } ),
          AppField(
            label: "생년월일",
            controller: birth,
            error: birthError,
            keyboard: TextInputType.number,
            formatters: [ BirthFormatter() ],
            next: true,
            onChanged: () { setState( () { birthError = ""; } ); },
          ),
          // 주소 : 휴대폰은 카카오 우편번호 검색 + 상세 주소 , 웹 ( 크롬 ) 은 웹뷰가 없어 직접 입력
          if( kIsWeb )
            AppField(
              label: "주소",
              controller: address,
              error: addressError,
              next: true,
              onChanged: () { setState( () { addressError = ""; } ); },
            )
          else
            Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              spacing: 6,
              children: [
                Text( "주소", style: font( 13, color: AppColors.sub ) ),
                if( road.isNotEmpty ) Text( road, style: font( 16 ) ),
                AppButton( road.isEmpty ? "주소 검색" : "다시 검색", kind: "line", onTap: onSearch ),
                if( addressError.isNotEmpty ) errorText( addressError ),
              ],
            ),
          if( !kIsWeb && road.isNotEmpty )
            AppField( label: "상세 주소 (선택)", controller: address, help: "동 · 호수를 적어 주세요", next: true ),
          AppField(
            label: "이메일 (선택)",
            controller: email,
            error: emailError,
            keyboard: TextInputType.emailAddress,
            onChanged: () { setState( () { emailError = ""; } ); },
          ),
        ],
      ),
      footer: AppFooter( children: [ AppButton( "다음", onTap: onNext ) ] ),
    );
  }
}
