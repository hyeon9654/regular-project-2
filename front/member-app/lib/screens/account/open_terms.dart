import "../../common/buttons.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "open_id_photo.dart";

// M12 계좌 개설 2/7 상품 약관 동의
class OpenTermsScreen extends StatefulWidget {
  final OpenForm form;

  const OpenTermsScreen( { super.key, required this.form } );

  @override
  State<OpenTermsScreen> createState() { return _OpenTermsScreenState(); }
}

class _OpenTermsScreenState extends State<OpenTermsScreen> {

  final List<String> items = [ "(필수) 예금거래 기본약관", "(필수) 상품설명서 확인", "(필수) 고유식별정보 처리" ];
  final List<bool> values = [ false, false, false ];

  @override
  Widget build( BuildContext context ) {
    // 셋 다 동의해야 다음으로
    final bool ready = !values.contains( false );
    return AppScreen(
      header: const AppHeader( "계좌 개설", step: "2 / 7" ),
      body: AppBody(
        children: [
          question( "상품 약관에 동의해 주세요" ),
          AgreeList( items: items, values: values, onChanged: () { setState( () { } ); } ),
        ],
      ),
      footer: AppFooter(
        children: [
          AppButton( "다음", onTap: ready ? () { Go.to( context, OpenIdPhotoScreen( form: widget.form ) ); } : null ),
        ],
      ),
    );
  }
}
