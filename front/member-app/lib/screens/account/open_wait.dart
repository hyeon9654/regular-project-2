import "dart:async";
import "../../api/account_api.dart";
import "../../api/client.dart";
import "../../common/buttons.dart";
import "../../common/go.dart";
import "../../common/result.dart";
import "../../common/ui.dart";
import "open_done.dart";

// M18-1 계좌 개설 접수됨
//   원장 서버가 5초 안에 답하지 못해 서버1 이 개설을 접수만 했을 때 ( 202 )
//   3초마다 서버1 에 "됐어요?" 를 묻고 , 다 만들어지면 M18 완료 화면 , 실패하면 다시 신청하라는 화면으로 바꾼다
//   홈으로 나가도 원장 서버가 켜지면 통장은 만들어진다 ( 다시 개설하려고 하면 이 화면으로 돌아온다 )
//   unsure : 개설을 보냈는데 답을 못 받아서 들어왔으면 true ( 접수됐는지 모르므로 "접수했어요" 라고 하지 않는다 )
class OpenWaitScreen extends StatefulWidget {
  final bool unsure;
  const OpenWaitScreen( { super.key, this.unsure = false } );

  @override
  State<OpenWaitScreen> createState() { return _OpenWaitScreenState(); }
}

class _OpenWaitScreenState extends State<OpenWaitScreen> {

  static const Duration gap = Duration( seconds: 3 );     // 묻는 간격

  Timer? timer;            // 3초마다 도는 시계
  bool asking = false;     // 묻는 중이면 true ( 답이 늦을 때 겹쳐서 묻지 않게 )
  String fail = "";        // 실패 글 ( 비어 있으면 아직 기다리는 중 )
  bool notFound = false;   // 확인할 개설이 없으면 true ( 이미 만들어졌을 수 있어서 실패라고 하지 않는다 )

  @override
  void initState() {
    super.initState();
    timer = Timer.periodic( gap, ( timer ) { check(); } );
  }

  @override
  void dispose() {
    timer?.cancel();
    super.dispose();
  }

  // 1. 서버1 에 묻기
  Future<void> check() async {
    if( asking ){ return; }
    asking = true;
    try {
      final String? no = await accountApi.checkOpen();
      if( !mounted || no == null ){ return; }                     // 1-1. 아직 만드는 중 → 3초 뒤 다시
      timer?.cancel();
      Go.only( context, OpenDoneScreen( no: no ) );                // 1-2. 다 만들어짐 → 완료 화면
    } on ApiError catch( e ) {
      if( e.code == "NO_ANSWER" ){ return; }                       // 1-3. 잠깐 연결이 안 됨 → 3초 뒤 다시
      timer?.cancel();                                             // 1-4. 그 밖의 오류는 더 묻지 않는다 ( 로그인 시간이 지나면 client 가 첫 화면으로 보낸다 )
      if( !mounted ){ return; }
      setState( () {
        notFound = e.code == "OPEN_NOT_FOUND";
        fail = notFound
            ? "이미 만들어졌을 수 있어요.\n새로 신청하기 전에 홈에서 내 통장을 확인해 주세요."
            : "계좌를 만들지 못했어요. 처음부터 다시 신청해 주세요.";
      } );
    } finally {
      asking = false;
    }
  }

  @override
  Widget build( BuildContext context ) {
    // 2. 실패
    if( fail.isNotEmpty ){
      return ResultScreen(
        kind: notFound ? "go" : "no",
        title: notFound ? "내 통장을 확인해 주세요" : "계좌 개설에 실패했어요",
        text: fail,
        footer: AppButton( "홈으로", onTap: () { Go.home( context ); } ),
      );
    }
    // 3. 답을 못 받아 결과를 확인하는 중
    if( widget.unsure ){
      return ResultScreen(
        kind: "go",
        title: "개설 결과를 확인하고 있어요",
        text: "서버의 답을 받지 못했어요. 통장이 만들어졌을 수 있으니 다시 신청하지 말고 잠시 기다려 주세요.",
        footer: AppButton( "홈으로", onTap: () { Go.home( context ); } ),
      );
    }
    // 4. 접수되어 기다리는 중
    return ResultScreen(
      kind: "go",
      title: "계좌 개설을 접수했어요",
      text: "통장을 만들고 있어요. 이 화면에서 기다리면 다 만들어졌을 때 바로 알려 드려요.\n홈으로 나가도 통장은 만들어져요.",
      footer: AppButton( "홈으로", onTap: () { Go.home( context ); } ),
    );
  }
}
