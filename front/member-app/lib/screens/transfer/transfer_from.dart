import "../../data/session.dart";
import "../../api/transfer_api.dart";
import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/colors.dart";
import "../../common/font.dart";
import "../../common/frame.dart";
import "../../common/go.dart";
import "../../common/inputs.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "transfer_to.dart";

// M30 이체 1/4 보내는 계좌 선택
class TransferFromScreen extends StatefulWidget {
  final Account? account;
  final AccountApi? queries;
  final TransferApi? api;
  const TransferFromScreen( { super.key, this.queries, this.api, this.account } );

  @override
  State<TransferFromScreen> createState() { return _TransferFromScreenState(); }
}

class _TransferFromScreenState extends State<TransferFromScreen> {
  AccountApi get queries => widget.queries ?? accountApi;
  TransferApi get api => widget.api ?? transferApi;
  late final int boundEpoch;
  bool get sameSession => Session.authEpoch == boundEpoch;
  bool get example => !queries.useServer && isExample;
  bool get canSend => api.writesAllowed ? queries.useServer : (example && !serverReads);
  void authenticationChanged() { if (mounted) setState(() {}); }


  List<Account> accounts = [ ];
  Account? account;            // 고른 통장
  String error = "";

  @override
  void initState() {
    super.initState();
    boundEpoch = Session.authEpoch;
    Session.authenticationChanges.addListener(authenticationChanged);
    load();
  }

  // 내 통장 불러오기 ( 첫 통장을 골라 둔다 )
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

  @override
  void dispose() {
    Session.authenticationChanges.removeListener(authenticationChanged);
    super.dispose();
  }

  @override
  Widget build( BuildContext context ) {
    if (!sameSession) return const Scaffold(body: Center(child: Text('같은 회원으로 다시 로그인해 주세요')));
    return AppScreen(
      header: const AppHeader( "이체", step: "1 / 4" ),
      body: AppBody(
        children: [
          question( "어느 계좌에서 보낼까요?" ),
          if (!canSend) const Text("조회 전용입니다. 실제 금융 거래는 아직 연결하지 않았습니다"),
          if( error.isNotEmpty ) errorText( error ),
          Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            spacing: 10,
            children: [ for( final Account row in accounts ) pickBox( row ) ],
          ),
        ],
      ),
      footer: AppFooter(
        children: [
          AppButton( "다음", onTap: account == null ? null : () { Go.to( context, TransferToScreen( from: account!, queries: queries, api: api ) ); } ),
        ],
      ),
    );
  }

  // 통장 하나
  Widget pickBox( Account row ) {
    final bool on = row.id == account?.id;
    return Tap(
      onTap: () { setState( () { account = row; } ); },
      child: Container(
        constraints: const BoxConstraints( minHeight: 76 ),
        padding: const EdgeInsets.symmetric( horizontal: 16 ),
        decoration: BoxDecoration(
          color: AppColors.white,
          border: Border.all( color: on ? AppColors.pink : AppColors.line2, width: on ? 1.5 : 1 ),
        ),
        child: Row(
          spacing: 12,
          children: [
            AppCheck( on ),
            Expanded(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                spacing: 2,
                children: [
                  Text( row.name, style: font( 15, weight: 600 ) ),
                  Text( row.no, style: font( 13, color: AppColors.sub, digit: true ) ),
                ],
              ),
            ),
            Text( row.balanceText, style: font( 15, weight: 600, digit: true ) ),
          ],
        ),
      ),
    );
  }
}
