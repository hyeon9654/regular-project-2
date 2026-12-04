import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/format.dart";
import "../../common/go.dart";
import "../../common/parts.dart";
import "../../common/result.dart";
import "../../common/ui.dart";
import "../../data/models.dart";
import "account_status.dart";
import "explain_write.dart";

// M39 동결 계좌 출금·이체 제한
class BlockedScreen extends StatefulWidget {
  const BlockedScreen( { super.key } );

  @override
  State<BlockedScreen> createState() { return _BlockedScreenState(); }
}

class _BlockedScreenState extends State<BlockedScreen> {

  Freeze? freeze;       // 동결 정보

  @override
  void initState() {
    super.initState();
    load();
  }

  // 동결 정보 불러오기 ( 못 불러오면 안내 글만 보여 준다 )
  Future<void> load() async {
    try {
      final Freeze info = await accountApi.readFreeze();
      if( !mounted ){ return; }
      setState( () { freeze = info; } );
    } on ApiError {
      return;
    }
  }

  @override
  Widget build( BuildContext context ) {
    return ResultScreen(
      kind: "no",
      title: "지금은 출금과 이체를\n할 수 없어요",
      text: "계좌가 동결됐어요. 입금은 할 수 있어요.",
      rows: freeze == null ? const [ ] : [
        InfoRow( "계좌", freeze!.accountNo ),
        InfoRow( "계좌 상태", "동결", child: AppTag.state( "동결" ) ),
        InfoRow( "제한 일시", fullText( freeze!.at ) ),
        InfoRow( "소명 제출 기한", "${dayText( freeze!.deadline )}까지" ),
      ],
      footer: TwoButtons(
        left: AppButton( "계좌 상태 확인", kind: "soft", onTap: () { Go.change( context, const AccountStatusScreen() ); } ),
        right: AppButton( "소명서류 제출", onTap: () { Go.change( context, const ExplainWriteScreen() ); } ),
      ),
      canBack: true,
    );
  }
}
