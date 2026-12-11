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
  const DepositAmountScreen( { super.key, this.account } );

  @override
  State<DepositAmountScreen> createState() { return _DepositAmountScreenState(); }
}

class _DepositAmountScreenState extends State<DepositAmountScreen> {

  List<Account> accounts = [ ];
  Account? account;            // 입금할 통장
  int amount = 0;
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

  @override
  Widget build( BuildContext context ) {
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
              error: account?.readOnly == true ? "조회 전용입니다. 실제 금융 거래는 아직 연결하지 않았습니다" : error,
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
          AppButton( "다음", onTap: account == null || account!.readOnly || amount == 0 ? null : () { Go.to( context, DepositCheckScreen( account: account!, amount: amount ) ); } ),
        ],
      ),
    );
  }
}
