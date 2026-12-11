import "../../common/buttons.dart";
import "../../common/format.dart";
import "../../common/go.dart";
import "../../common/parts.dart";
import "../../common/result.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "withdraw_amount.dart";

// M28 출금 완료
class WithdrawDoneScreen extends StatelessWidget {
  final Deal deal;

  const WithdrawDoneScreen( { super.key, required this.deal } );

  @override
  Widget build( BuildContext context ) {
    return ResultScreen(
      kind: "ok",
      title: "출금을 완료했어요",
      text: "${deal.money}을 출금했어요",
      strong: deal.money,
      rows: [
        InfoRow( "처리 상태", deal.status, child: AppTag.state( deal.status ) ),
        InfoRow( deal.createdAt == null ? "거래 일시" : "요청 일시", fullText( deal.createdAt ?? deal.at ) ),
        if (deal.processedAt != null) InfoRow("처리 확정 일시", fullText(deal.processedAt!)),
        if (deal.queryWarning.isNotEmpty) InfoRow("조회 안내", deal.queryWarning),
        InfoRow( "출금 계좌", deal.accountNo ),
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

// M29 출금 실패 ( 잔액 부족 )
class WithdrawFailScreen extends StatelessWidget {
  final Deal deal;
  final Account? account;   // 출금하려던 통장 ( 거래 내역에서 열었으면 없음 )
  final bool canBack;       // 거래 내역에서 열었으면 true

  const WithdrawFailScreen( { super.key, required this.deal, this.account, this.canBack = false } );

  @override
  Widget build( BuildContext context ) {
    return ResultScreen(
      kind: "no",
      title: "출금하지 못했어요",
      text: deal.reason == "잔액 부족" || deal.reason.isEmpty ? "출금 가능 잔액이 부족해요" : deal.reason,
      rows: [
        InfoRow( "처리 상태", deal.status, child: AppTag.state( deal.status ) ),
        InfoRow( "출금 계좌", deal.accountNo ),
        InfoRow( "출금 금액", deal.money ),
        if( account != null ) InfoRow( "출금 가능 잔액", account!.balanceText ),
        InfoRow( "요청번호", deal.requestNo ),
      ],
      footer: TwoButtons(
        left: AppButton( "홈으로", kind: "soft", onTap: () { Go.home( context ); } ),
        right: AppButton( "금액 다시 입력", onTap: () { Go.restart( context, WithdrawAmountScreen( account: account ) ); } ),
      ),
      canBack: canBack,
    );
  }
}
