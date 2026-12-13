import "../../data/session.dart";
import "../../api/transfer_api.dart";
import "package:flutter/services.dart";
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
import "transfer_amount.dart";

// M31 이체 2/4 받는 계좌번호 입력 ( 오류 : M37 없는 계좌 , M38 보내는 계좌와 같은 계좌 )
class TransferToScreen extends StatefulWidget {
  final Account from;       // 보내는 통장

  final AccountApi? queries;
  final TransferApi? api;
  const TransferToScreen( { super.key, this.queries, this.api, required this.from } );

  @override
  State<TransferToScreen> createState() { return _TransferToScreenState(); }
}

class _TransferToScreenState extends State<TransferToScreen> {
  AccountApi get queries => widget.queries ?? accountApi;
  TransferApi get api => widget.api ?? transferApi;
  late final int boundEpoch;
  bool get sameSession => Session.authEpoch == boundEpoch;
  void authenticationChanged() { if (mounted) setState(() {}); }


  final TextEditingController no = TextEditingController();
  List<Receiver> recent = [ ];       // 최근 보낸 계좌
  String error = "";
  String recentError = '';
  bool checking = false;
  int lookupSerial = 0;
  void numberChanged() {
    lookupSerial++;
    if (mounted) setState(() { error = ''; checking = false; });
  }

  @override
  void initState() {
    super.initState();
    boundEpoch = Session.authEpoch;
    Session.authenticationChanges.addListener(authenticationChanged);
    no.addListener(numberChanged);
    load();
  }

  @override
  void dispose() {
    no.removeListener(numberChanged);
    no.dispose();
    Session.authenticationChanges.removeListener(authenticationChanged);
    super.dispose();
  }

  // 1. 최근 보낸 계좌 불러오기 ( 못 불러와도 번호는 직접 적을 수 있다 )
  Future<void> load() async {
    try {
      final List<Receiver> list = await queries.readRecent();
      if( !mounted || !sameSession ){ return; }
      setState( () { recent = list; } );
    } on ApiError catch (e) {
      if (mounted && sameSession) setState(() { recentError = e.message; });
    }
  }

  // 2. 최근 보낸 계좌를 누르면 번호를 채운다
  void pick( Receiver row ) {
    setState( () {
      no.text = row.no;
      error = "";
    } );
  }

  // 3. 다음
  Future<void> onNext() async {
    if (!sameSession || checking) return;
    final input = no.text;
    // 3-1. 번호 모양 ( 숫자와 줄표 , 20자 이하 , 서버1 과 같은 규칙 )
    if( !RegExp( r"^[0-9]+(-[0-9]+)*$" ).hasMatch( no.text ) || no.text.length > 20 ){
      setState( () { error = "계좌번호를 다시 확인해 주세요."; } );
      return;
    }
    // 3-2. 보내는 계좌와 같은 계좌 ( M38 )
    if( no.text.replaceAll( "-", "" ) == widget.from.no.replaceAll( "-", "" ) ){
      setState( () { error = "보내는 계좌와 같은 계좌로는 이체할 수 없어요."; } );
      return;
    }
    try {
      final serial = ++lookupSerial;
      setState(() { checking = true; error = ''; });
      // 3-3. 받는 사람 찾기 , 없으면 M37
      final Receiver? to;
      try {
        to = await queries.findReceiver(input);
      } on ApiError catch (e) {
        if (mounted && sameSession && serial == lookupSerial && input == no.text) {
          setState(() { checking = false; error = e.message; });
        }
        return;
      }
      if( !mounted || !sameSession || serial != lookupSerial || input != no.text ){ return; }
      setState(() { checking = false; });
      if( to == null ){
        setState( () { error = "없는 계좌번호예요. 다시 확인해 주세요."; } );
        return;
      }
      Go.to( context, TransferAmountScreen( from: widget.from, to: to, queries: queries, api: api ) );
    } on ApiError catch( e ) {
      if( !mounted || !sameSession ){ return; }
      setState( () { error = e.message; } );
    }
  }

  @override
  Widget build( BuildContext context ) {
    final bool ready = sameSession && no.text.isNotEmpty && !checking;
    if (!sameSession) return const Scaffold(body: Center(child: Text('같은 회원으로 다시 로그인해 주세요')));
    return AppScreen(
      header: const AppHeader( "이체", step: "2 / 4" ),
      body: AppBody(
        children: [
          question( "받는 계좌번호를 입력해 주세요" ),
          AppField(
            label: "받는 Fink! 계좌번호",
            controller: no,
            help: "Fink! 계좌끼리만 보낼 수 있어요",
            error: error,
            keyboard: TextInputType.phone,       // 숫자와 줄표를 누를 수 있는 자판
            formatters: [ FilteringTextInputFormatter.allow( RegExp( "[0-9-]" ) ), LengthLimitingTextInputFormatter( 20 ) ],
            onChanged: () { setState( () { error = ""; } ); },
          ),
          // 최근 보낸 계좌
          if (recentError.isNotEmpty) Text('최근 계좌 조회 실패: $recentError'),
          if( recent.isNotEmpty )
            Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Padding(
                  padding: const EdgeInsets.symmetric( vertical: 8 ),
                  child: Text( "최근 보낸 계좌", style: font( 15, weight: 600 ) ),
                ),
                for( final Receiver row in recent ) recentLine( row ),
              ],
            ),
        ],
      ),
      footer: AppFooter( children: [ AppButton( "다음", onTap: ready ? onNext : null ) ] ),
    );
  }

  // 최근 보낸 계좌 하나
  Widget recentLine( Receiver row ) {
    return Tap(
      onTap: () { pick( row ); },
      child: Container(
        constraints: const BoxConstraints( minHeight: 64 ),
        decoration: const BoxDecoration( border: Border( top: BorderSide( color: AppColors.line3 ) ) ),
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: 2,
          children: [
            Text( row.name, style: font( 15, weight: 500 ) ),
            Text( "Fink! ${row.no}", style: font( 13, color: AppColors.sub, digit: true ) ),
          ],
        ),
      ),
    );
  }
}
