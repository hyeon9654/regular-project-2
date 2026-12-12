import "../../common/buttons.dart";
import "../../common/format.dart";
import "../../common/go.dart";
import "../../common/parts.dart";
import "../../common/result.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "../status/account_status.dart";

// M34 이체 완료
class TransferDoneScreen extends StatelessWidget {
  final Deal deal;

  const TransferDoneScreen( { super.key, required this.deal } );

  @override
  Widget build( BuildContext context ) {
    return ResultScreen(
      kind: "ok",
      title: "이체를 완료했어요",
      text: "${deal.name}님에게 ${deal.money}을 보냈어요",
      strong: deal.money,
      rows: [
        InfoRow( "처리 상태", deal.status, child: AppTag.state( deal.status ) ),
        InfoRow( deal.createdAt == null ? "거래 일시" : "요청 일시", fullText( deal.createdAt ?? deal.at ) ),
        if (deal.processedAt != null) InfoRow("처리 확정 일시", fullText(deal.processedAt!)),
        if (deal.queryWarning.isNotEmpty) InfoRow("조회 안내", deal.queryWarning),
        InfoRow( "보내는 계좌", deal.accountNo ),
        InfoRow( "받는 계좌", deal.otherNo ),
        InfoRow( "이체 금액", deal.money ),
        InfoRow( "거래 후 잔액", deal.afterText ),
        InfoRow( "거래번호", deal.txNo ),
        InfoRow( "요청번호", deal.requestNo ),
      ],
      footer: TwoButtons(
        left: AppButton( "거래 내역 보기", kind: "soft", onTap: () { Go.deals( context, account: deal.accountId == null ? null : Account(id: deal.accountId!, no: deal.accountNo, name: "계좌", balance: null, readOnly: true) ); } ),
        right: AppButton( "확인", onTap: () { Go.home( context ); } ),
      ),
    );
  }
}

// M35 이체 실패
class TransferFailScreen extends StatelessWidget {
  final Deal deal;
  final bool canBack;       // 거래 내역에서 열었으면 true

  const TransferFailScreen( { super.key, required this.deal, this.canBack = false } );

  @override
  Widget build( BuildContext context ) {
    return ResultScreen(
      kind: "no",
      title: "이체하지 못했어요",
      text: "계좌에서 돈은 빠져나가지 않았어요",
      rows: [
        InfoRow( "처리 상태", deal.status, child: AppTag.state( deal.status ) ),
        InfoRow( "요청 일시", fullText( deal.at ) ),
        InfoRow( "보내는 계좌", deal.accountNo ),
        InfoRow( "받는 계좌", deal.otherNo ),
        InfoRow( "이체 금액", deal.money ),
        InfoRow( "거절 이유", deal.reason ),
        InfoRow( "요청번호", deal.requestNo ),
      ],
      footer: TwoButtons(
        left: AppButton( "홈으로", kind: "soft", onTap: () { Go.home( context ); } ),
        right: AppButton( "계좌 상태 확인", onTap: () { Go.to( context, const AccountStatusScreen() ); } ),
      ),
      canBack: canBack,
    );
  }
}
