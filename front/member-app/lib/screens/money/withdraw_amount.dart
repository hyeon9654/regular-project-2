import "../../data/session.dart";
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

  final AccountApi? queries;
  final TransferApi? api;
  const WithdrawAmountScreen( { super.key, this.queries, this.api, this.account } );

  @override
  State<WithdrawAmountScreen> createState() { return _WithdrawAmountScreenState(); }
}

class _WithdrawAmountScreenState extends State<WithdrawAmountScreen> {
  AccountApi get queries => widget.queries ?? accountApi;
  TransferApi get api => widget.api ?? transferApi;
  late final int boundEpoch;
  bool get sameSession => Session.authEpoch == boundEpoch;
  bool get example => !queries.useServer && isExample;
  bool get canSend => api.writesAllowed ? queries.useServer : (example && !serverReads);
  void authenticationChanged() { if (mounted) setState(() {}); }


  List<Account> accounts = [ ];
  Account? account;             // 출금할 통장
  int amount = 0;
  bool confirming = false;
  bool sending = false;         // 보내는 중이면 다시 누를 수 없게
  String error = "";

  @override
  void initState() {
    super.initState();
    boundEpoch = Session.authEpoch;
    Session.authenticationChanges.addListener(authenticationChanged);
    load();
  }

  // 내 통장 불러오기
  Future<void> load() async {
    try {
      final List<Account> list = await queries.readAccounts();
      await queries.readBalances(list);
      if( !mounted || !sameSession ){ return; }
      setState( () {
        accounts = list;
        account = widget.account == null ? list.firstOrNull
            : list.where((row) => row.id == widget.account!.id).firstOrNull;
        if (widget.account != null && account == null) error = "선택한 계좌를 목록에서 확인할 수 없습니다";
      } );
    } on ApiError catch( e ) {
      if( !mounted || !sameSession ){ return; }
      setState( () { error = e.message; } );
    }
  }

  // 금액 바꾸기
  void change( int value ) {
    setState( () { amount = value; } );
  }

  // 출금하기 : 계좌 비밀번호 ( M27-1 ) 를 넣고 맞으면 send
  Future<void> onSend() async {
    if (sending || confirming || !sameSession || !canSend || account == null || amount <= 0) return;
    setState(() { confirming = true; });
    try { await Go.to(context, PasswordCheckScreen(title: "출금", account: account!, onDone: send, exampleMode: example)); }
    finally { if (mounted) setState(() { confirming = false; }); }
  }

  // 출금 요청 보내기
  Future<void> send(String accountPassword) async {
    if (sending || !sameSession || !canSend) return;
    setState( () { sending = true; } );
    try {
      final Deal deal = await api.send( account: account!, type: "출금", accountPassword: accountPassword, amount: amount );
      if( !mounted || !sameSession ){ return; }
      if (deal.status == '완료' && queries.useServer) await queries.readBalance(account!);
      if (!mounted || !sameSession) return;
      // 결과에 맞는 화면 ( 완료 M28 , 거절 M29 , 처리중 M40 )
      if( deal.status == "완료" ){ Go.only( context, WithdrawDoneScreen( deal: deal ) ); }
      else if( deal.status == "거절" ){ Go.only( context, WithdrawFailScreen( deal: deal, account: account ) ); }
      else { Go.only( context, PendingScreen( deal: deal, api: api ) ); }
    } on ApiError catch (e) {
      if (mounted && sameSession) setState(() { error = e.message; });
      rethrow;
    } finally {
      if (mounted) setState(() { sending = false; });
    }
  }

  @override
  void dispose() {
    Session.authenticationChanges.removeListener(authenticationChanged);
    super.dispose();
  }

  @override
  Widget build( BuildContext context ) {
    if (!sameSession) return const Scaffold(body: Center(child: Text('같은 회원으로 다시 로그인해 주세요')));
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
                  SmallInfo( account!.balanceFromLedger ? "원장 잔액" : account!.readOnly ? "사본 잔액 (출금 가능 금액 아님)" : "출금 가능 잔액", account!.balanceText ),
                ],
              ),
            ),
          // 2. 금액
          Expanded(
            child: AmountArea(
              label: "출금할 금액",
              amount: amount,
              error: error.isNotEmpty ? error : !canSend ? "조회 전용입니다. 실제 금융 거래는 아직 연결하지 않았습니다" : "",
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
          AppButton( "출금하기", onTap: account == null || amount == 0 || sending || confirming || !canSend ? null : onSend ),
        ],
      ),
    );
  }
}
