import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/parts.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "open_terms.dart";

// M11 계좌 개설 1/8 상품 안내
class OpenProductScreen extends StatelessWidget {
  const OpenProductScreen( { super.key } );

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "계좌 개설", step: "1 / 8" ),
      body: AppBody(
        children: [
          PinkCard(
            height: 196,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              mainAxisAlignment: MainAxisAlignment.end,
              spacing: 6,
              children: [
                Text( "입출금 통장", style: font( 24, weight: 700, color: AppColors.white ) ),
                Text( "수수료 없음 · 언제든 입출금", style: font( 14, color: AppColors.white ) ),
              ],
            ),
          ),
          InfoList( [ InfoRow( "금리", "연 0.1%" ), InfoRow( "준비물", "신분증" ) ] ),
        ],
      ),
      footer: AppFooter(
        children: [
          // 지금부터 고르는 값을 form 하나에 모은다
          AppButton( "개설하기", onTap: () { Go.to( context, OpenTermsScreen( form: OpenForm() ) ); } ),
        ],
      ),
    );
  }
}
