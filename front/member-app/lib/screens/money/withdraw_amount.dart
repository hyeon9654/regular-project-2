import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../api/transfer_api.dart";
import "../../common/buttons.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/parts.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "../status/pending.dart";
import "amount.dart";
import "password_check.dart";
import "withdraw_result.dart";

// M27 출금 금액 입력
class WithdrawAmountScreen extends StatefulWidget {
  final Account? account;       // 처음에 고를 통장 ( 없으면 첫 통장 )

  const WithdrawAmountScreen( { super.key, this.account } );

  @override
  State<WithdrawAmountScreen> createState() { return _WithdrawAmountScreenState(); }
}

class _WithdrawAmountScreenState extends State<WithdrawAmountScreen> {

  List<Account> accounts = [ ];
  Account? account;             // 출금할 통장
  int amount = 0;
  bool confirming = false;
  bool sending = false;         // 보내는 중이면 다시 누를 수 없게
  String error = "";

  @override
  void initState() {
    super.initState();
    load();
  }

  // 내 통장 불러오기
  Future<void> load() async {
    try {
      final List<Account> list = await accountApi.readAccounts();
      if( !mounted ){ return; }
      setState( () {
        accounts = list;
        account = widget.account == null ? list.firstOrNull
            : list.where((row) => row.id == widget.account!.id).firstOrNull;
        if (widget.account != null && account == null) error = "선택한 계좌를 목록에서 확인할 수 없습니다";
      } );
    } on ApiError catch( e ) {
      if( !mounted ){ return; }
      setState( () { error = e.message; } );
    }
  }

  // 금액 바꾸기
  void change( int value ) {
    setState( () { amount = value; } );
  }

  // 출금하기 : 계좌 비밀번호 ( M27-1 ) 를 넣고 맞으면 send
  Future<void> onSend() async {
    if (sending || confirming || account!.readOnly || serverReads || !isExample) return;
    setState(() { confirming = true; });
    try { await Go.to(context, PasswordCheckScreen(title: "출금", account: account!, onDone: send)); }
    finally { if (mounted) setState(() { confirming = false; }); }
  }

  // 출금 요청 보내기
  Future<void> send(String accountPassword) async {
    if (sending) return;
    setState( () { sending = true; } );
    try {
      final Deal deal = await transferApi.send( account: account!, type: "출금", accountPassword: accountPassword, amount: amount );
      if( !mounted ){ return; }
      // 결과에 맞는 화면 ( 완료 M28 , 거절 M29 , 처리중 M40 )
      if( deal.status == "완료" ){ Go.only( context, WithdrawDoneScreen( deal: deal ) ); }
      else if( deal.status == "거절" ){ Go.only( context, WithdrawFailScreen( deal: deal, account: account ) ); }
      else { Go.only( context, PendingScreen( deal: deal ) ); }
    } on ApiError catch (e) {
      if (mounted) setState(() { error = e.message; sending = false; });
    }
  }

  @override
  Widget build( BuildContext context ) {
    return AppScreen(
      header: const AppHeader( "출금" ),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          // 1. 출금할 통장과 잔액
          if( account != null )
            Padding(
              padding: const EdgeInsets.fromLTRB( 20, 8, 20, 0 ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                spacing: 8,
                children: [
                  AccountBox(
                    label: "출금 계좌",
                    account: account!,
                    accounts: accounts,
                    onChanged: ( row ) { setState( () { account = row; } ); },
                  ),
                  SmallInfo( account!.readOnly ? "사본 잔액 (출금 가능 금액 아님)" : "출금 가능 잔액", account!.balanceText ),
                ],
              ),
            ),
          // 2. 금액
          Expanded(
            child: AmountArea(
              label: "출금할 금액",
              amount: amount,
              error: account?.readOnly == true ? "조회 전용입니다. 실제 금융 거래는 아직 연결하지 않았습니다" : error,
              chips: [
                AmountChip( "+1만", onTap: () { change( plus( amount, 10000 ) ); } ),
                AmountChip( "+5만", onTap: () { change( plus( amount, 50000 ) ); } ),
                AmountChip( "+10만", onTap: () { change( plus( amount, 100000 ) ); } ),
                AmountChip( "전액", onTap: () { if( account?.readOnly == false && account?.balance != null ){ change( account!.balance! ); } } ),
              ],
            ),
          ),
          // 3. 숫자판
          Keypad(
            left: "00",
            onNumber: ( number ) { change( push( amount, number ) ); },
            onDelete: () { change( pop( amount ) ); },
          ),
        ],
      ),
      footer: AppFooter(
        children: [
          AppButton( "출금하기", onTap: account == null || account!.readOnly || amount == 0 || sending || confirming || serverReads || !isExample ? null : onSend ),
        ],
      ),
    );
  }
}
