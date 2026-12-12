import "../../common/buttons.dart";
import "../../common/format.dart";
import "../../common/go.dart";
import "../../common/parts.dart";
import "../../common/result.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "deposit_amount.dart";

// M25 입금 완료
class DepositDoneScreen extends StatelessWidget {
  final Deal deal;

  const DepositDoneScreen( { super.key, required this.deal } );

  @override
  Widget build( BuildContext context ) {
    return ResultScreen(
      kind: "ok",
      title: "입금을 완료했어요",
      text: "${deal.money}이 들어왔어요",
      strong: deal.money,
      rows: [
        InfoRow( "처리 상태", deal.status, child: AppTag.state( deal.status ) ),
        InfoRow( deal.createdAt == null ? "거래 일시" : "요청 일시", fullText( deal.createdAt ?? deal.at ) ),
        if (deal.processedAt != null) InfoRow("처리 확정 일시", fullText(deal.processedAt!)),
        if (deal.queryWarning.isNotEmpty) InfoRow("조회 안내", deal.queryWarning),
        InfoRow( "입금 계좌", deal.accountNo ),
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

// M26 입금 실패
class DepositFailScreen extends StatelessWidget {
  final Deal deal;
  final bool canBack;       // 거래 내역에서 열었으면 true

  const DepositFailScreen( { super.key, required this.deal, this.canBack = false } );

  @override
  Widget build( BuildContext context ) {
    return ResultScreen(
      kind: "no",
      title: "입금하지 못했어요",
      text: deal.reason.isEmpty ? "승인을 확인하지 못했어요" : deal.reason,
      rows: [
        InfoRow( "처리 상태", deal.status, child: AppTag.state( deal.status ) ),
        InfoRow( "입금 계좌", deal.accountNo ),
        InfoRow( "입금 금액", deal.money ),
        InfoRow( "요청번호", deal.requestNo ),
      ],
      footer: TwoButtons(
        left: AppButton( "홈으로", kind: "soft", onTap: () { Go.home( context ); } ),
        right: AppButton( "다시 입금하기", onTap: () { Go.restart( context, const DepositAmountScreen() ); } ),
      ),
      canBack: canBack,
    );
  }
}
