import "../../api/transfer_api.dart";
import "../../data/session.dart";
import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "amount.dart";
import "deposit_check.dart";

// M23 입금 금액 입력
class DepositAmountScreen extends StatefulWidget {
  final Account? account;
  final AccountApi? queries;
  final TransferApi? api;
  // Supplied by the explicit isolated fixture, never issued by the app.
  final String? depositReference;
  const DepositAmountScreen( { super.key, this.queries, this.api, this.depositReference, this.account } );

  @override
  State<DepositAmountScreen> createState() { return _DepositAmountScreenState(); }
}

class _DepositAmountScreenState extends State<DepositAmountScreen> {
  AccountApi get queries => widget.queries ?? accountApi;
  TransferApi get api => widget.api ?? transferApi;
  late final int boundEpoch;
  bool get sameSession => Session.authEpoch == boundEpoch;
  bool get example => !queries.useServer && isExample;
  bool get canSend => api.writesAllowed ? queries.useServer : (example && !serverReads);
  void authenticationChanged() { if (mounted) setState(() {}); }


  List<Account> accounts = [ ];
  Account? account;            // 입금할 통장
  int amount = 0;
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

  @override
  void dispose() {
    Session.authenticationChanges.removeListener(authenticationChanged);
    super.dispose();
  }

  @override
  Widget build( BuildContext context ) {
    if (!sameSession) return const Scaffold(body: Center(child: Text('같은 회원으로 다시 로그인해 주세요')));
    return AppScreen(
      header: const AppHeader( "입금" ),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          // 1. 입금할 통장
          if( account != null )
            Padding(
              padding: const EdgeInsets.fromLTRB( 20, 8, 20, 0 ),
              child: AccountBox(
                label: "입금 계좌",
                account: account!,
                accounts: accounts,
                onChanged: ( row ) { setState( () { account = row; } ); },
              ),
            ),
          // 2. 금액
          Expanded(
            child: AmountArea(
              label: "입금할 금액",
              amount: amount,
              error: error.isNotEmpty ? error : !canSend ? "조회 전용입니다. 운영 입금 승인은 아직 연결하지 않았습니다" : "",
              chips: [
                AmountChip( "+1만", onTap: () { change( plus( amount, 10000 ) ); } ),
                AmountChip( "+5만", onTap: () { change( plus( amount, 50000 ) ); } ),
                AmountChip( "+10만", onTap: () { change( plus( amount, 100000 ) ); } ),
                AmountChip( "+100만", onTap: () { change( plus( amount, 1000000 ) ); } ),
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
          AppButton( "다음", onTap: account == null || amount == 0 || !canSend ? null : () { Go.to( context, DepositCheckScreen( account: account!, amount: amount, queries: queries, api: api, depositReference: widget.depositReference ) ); } ),
        ],
      ),
    );
  }
}
