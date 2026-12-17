import "../../data/session.dart";
import "../../api/transfer_api.dart";
import "../../api/account_api.dart";
import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/format.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/parts.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "../money/amount.dart";
import "transfer_check.dart";

// M32 이체 3/4 금액 입력 ( 오류 : M36 잔액 부족 )
class TransferAmountScreen extends StatefulWidget {
  final Account from;       // 보내는 통장
  final Receiver to;        // 받는 사람

  final AccountApi? queries;
  final TransferApi? api;
  const TransferAmountScreen( { super.key, this.queries, this.api, required this.from, required this.to } );

  @override
  State<TransferAmountScreen> createState() { return _TransferAmountScreenState(); }
}

class _TransferAmountScreenState extends State<TransferAmountScreen> {
  AccountApi get queries => widget.queries ?? accountApi;
  TransferApi get api => widget.api ?? transferApi;
  late final int boundEpoch;
  bool get sameSession => Session.authEpoch == boundEpoch;
  void authenticationChanged() { if (mounted) setState(() {}); }


  int amount = 0;

  @override
  void initState() {
    super.initState(); boundEpoch = Session.authEpoch;
    Session.authenticationChanges.addListener(authenticationChanged);
  }

  // 금액 바꾸기
  void change( int value ) {
    setState( () { amount = value; } );
  }

  @override
  void dispose() {
    Session.authenticationChanges.removeListener(authenticationChanged);
    super.dispose();
  }

  @override
  Widget build( BuildContext context ) {
    final int? balance = widget.from.balance;
    final bool over = !widget.from.readOnly && balance != null && amount > balance;
    if (!sameSession) return const Scaffold(body: Center(child: Text('같은 회원으로 다시 로그인해 주세요')));
    return AppScreen(
      header: const AppHeader( "이체", step: "3 / 4" ),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          // 1. 받는 사람
          Padding(
            padding: const EdgeInsets.fromLTRB( 20, 4, 20, 0 ),
            child: Column(
              spacing: 2,
              children: [
                Text( "${widget.to.name}님에게", style: font( 17, weight: 600 ) ),
                Text( "Fink! ${widget.to.no}", style: font( 13, color: AppColors.sub, digit: true ) ),
              ],
            ),
          ),
          // 2. 금액
          Expanded(
            child: AmountArea(
              amount: amount,
              error: over ? "이체 가능 잔액보다 큰 금액이에요" : "",
              chips: [
                AmountChip( "+1만", onTap: () { change( plus( amount, 10000 ) ); } ),
                AmountChip( "+5만", onTap: () { change( plus( amount, 50000 ) ); } ),
                AmountChip( "+10만", onTap: () { change( plus( amount, 100000 ) ); } ),
                AmountChip( "전액", onTap: () { if (balance != null && !widget.from.readOnly) change( balance ); } ),
              ],
            ),
          ),
          // 3. 잔액
          Container(
            margin: const EdgeInsets.fromLTRB( 20, 0, 20, 8 ),
            padding: const EdgeInsets.symmetric( horizontal: 14, vertical: 6 ),
            color: AppColors.soft,
            child: Column(
              children: [
                SmallInfo( "보내는 계좌", widget.from.no ),
                SmallInfo( widget.from.balanceFromLedger ? "원장 잔액" : widget.from.readOnly ? "사본 잔액 (출금 가능 금액 아님)" : "이체 가능 잔액", widget.from.balanceText ),
                SmallInfo( "이체 후 예상 잔액", over || balance == null || widget.from.readOnly ? "-" : won( balance - amount ) ),
              ],
            ),
          ),
          // 4. 숫자판
          Keypad(
            left: "00",
            onNumber: ( number ) { change( push( amount, number ) ); },
            onDelete: () { change( pop( amount ) ); },
          ),
        ],
      ),
      footer: AppFooter(
        children: [
          AppButton(
            "다음",
            onTap: over || amount == 0 ? null : () { Go.to( context, TransferCheckScreen( from: widget.from, to: widget.to, amount: amount, queries: queries, api: api ) ); },
          ),
        ],
      ),
    );
  }
}
