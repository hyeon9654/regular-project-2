import 'dart:async';
import 'package:flutter/services.dart';
import '../../common/ui.dart';
import '../../common/colors.dart';
import '../../common/font.dart';
import '../../common/buttons.dart';
import '../../common/icons.dart';
import '../../api/credit_api.dart';
import '../../api/client.dart';
import '../../api/account_api.dart';
import '../../data/session.dart';
import 'credit_widgets.dart';

class CreditMoneyScreen extends StatefulWidget {
 final CreditApi api;final CreditRow contract;final String kind;final String accountLabel;final bool recover;
 const CreditMoneyScreen({super.key,required this.api,required this.contract,required this.kind,required this.accountLabel,this.recover=false});
 @override State<CreditMoneyScreen> createState()=>_MoneyState();
}
class _MoneyState extends State<CreditMoneyScreen> {
 String digits='',error='';bool busy=false,enteringPassword=false;CreditRow? result;int generation=0,polls=0;Timer? timer;
 String? owner;int epoch=0;
 bool get draw=>widget.kind=='DRAW';
 String get state=>result==null?'':creditMap(result!['intent'])['state']?.toString()??'';
 bool get done=>['CREDIT_COMMITTED','RECONCILED'].contains(state) && result?['booking'] is List && (result!['booking'] as List).isNotEmpty;
 bool get authorizationReady=>result?['authorizationReady']==true;
 bool get authorizationExpired=>result?['authorizationExpired']==true;
 bool get rejected=>result?['definitivelyRejected']==true&&state=='REVIEW_REQUIRED';
 @override void initState(){super.initState();owner=Session.customerId;epoch=Session.authEpoch;Session.authenticationChanges.addListener(changed);if(widget.recover){WidgetsBinding.instance.addPostFrameCallback((_)=>refresh());}}
 void changed(){generation++;timer?.cancel();if(mounted)setState((){result=null;digits='';error='로그인이 변경됐습니다. 이 화면을 닫아 주세요.';busy=false;});}
 bool current(int n)=>mounted&&n==generation&&owner==Session.customerId&&epoch==Session.authEpoch;
 @override void dispose(){generation++;timer?.cancel();Session.authenticationChanges.removeListener(changed);super.dispose();}
 Future<void> run(Future<void> Function() action)async{if(busy||owner!=Session.customerId||epoch!=Session.authEpoch)return;final n=++generation;setState((){busy=true;error='';});try{await action();}on ApiError catch(e){if(current(n))setState(()=>error=e.message);}catch(_){if(current(n))setState(()=>error='처리 결과를 확인하지 못했습니다. 새 거래 대신 기존 거래 확인을 선택해 주세요.');}finally{if(current(n))setState(()=>busy=false);}}
 Future<void> refresh()=>run(()async{final saved=await widget.api.saved();if(saved==null)throw ApiError('NO_PENDING','저장된 거래가 없습니다.');final response=await widget.api.recover(saved);if(owner==Session.customerId&&epoch==Session.authEpoch&&mounted){setState(()=>result=response);if(done){await refreshAccounts();}else{poll();}}});
 void poll(){timer?.cancel();if(++polls>15||state=='REVIEW_REQUIRED'||state=='PREPARED'&&!authorizationReady)return;timer=Timer(const Duration(seconds:2),(){if(mounted&&!busy)refresh();});}
 Future<void> refreshAccounts()async{
  final accounts=await AccountApi(connection:widget.api.connection,useServer:true).readAccounts();
  final id=widget.contract['external_account_id'];
  for(final a in accounts.where((a)=>a.id==id)){
   await widget.api.connection.get('/api/customer/transfers/accounts/${a.id}/balance');
   await AccountApi(connection:widget.api.connection,useServer:true).readDeals(a,'전체',0,4);
  }
  await widget.api.object('/contracts/${widget.contract['contract_id']}');
 }
 Future<void> prepare()async{
  final amount=int.tryParse(digits)??0;if(amount<=0)return;
  final yes=await showDialog<bool>(context:context,builder:(c)=>AlertDialog(title:Text(draw?'인출 조건 확인':'일반 상환 동의'),content:Text('${creditWon(amount)}\n${widget.accountLabel}\n\n${draw?'서버의 최신 이용 자격과 한도 확인 후 입금됩니다.':'연체이자 → 미납 일반이자 → 원금 순서로 충당합니다. 원금 충당액만큼 한도가 복원됩니다.'}'),actions:[TextButton(onPressed:()=>Navigator.pop(c,false),child:const Text('취소')),TextButton(onPressed:()=>Navigator.pop(c,true),child:const Text('동의하고 요청'))]));
  if(yes!=true||!mounted)return;
  await run(()async{final response=await widget.api.begin(widget.contract['contract_id'],widget.kind,amount);if(mounted&&owner==Session.customerId&&epoch==Session.authEpoch)setState(()=>result=response);});
 }
 Future<void> authorize()async{
  if(busy||enteringPassword||state!='PREPARED'||authorizationReady||authorizationExpired||owner!=Session.customerId||epoch!=Session.authEpoch)return;
  setState(()=>enteringPassword=true);
  String? value;
  try {
   value=await Navigator.of(context).push<String>(MaterialPageRoute(builder:(_)=>CreditAccountPasswordScreen(accountLabel:widget.accountLabel)));
  } finally {
   if(mounted)setState(()=>enteringPassword=false);
  }
  if(value==null||!mounted||owner!=Session.customerId||epoch!=Session.authEpoch)return;
  var authorized=false;
  final password=value;
  await run(()async{await widget.api.authorize(result!,password);authorized=true;});
  if(authorized&&mounted)await refresh();
 }
 @override Widget build(BuildContext context){
  final booking=done?creditMap((result!['booking'] as List).first):<String,dynamic>{};
  final allocation=result?['command'] is Map && (result!['command'] as Map)['payload'] is Map ? creditMap((result!['command'] as Map)['payload']) : <String,dynamic>{};
  return creditPage(context,draw?'인출하기':'상환하기',[
   if(result==null)...[
    creditNote(widget.accountLabel),Text(creditWon(int.tryParse(digits)??0),style:font(36,weight:700)),
    creditLine(draw?'현재 가용 한도':'현재 이용 원금',creditWon(widget.contract[draw?'available_limit':'used_principal'])),
    if(!draw)creditNote('상환 가능 총액과 이자 충당 내역은 서버가 요청 시 확정합니다. 초과 상환은 거부됩니다.'),
    Wrap(spacing:8,runSpacing:8,children:[for(final x in [100000,500000,1000000]) OutlinedButton(onPressed:busy?null:()=>setState(()=>digits=((int.tryParse(digits)??0)+x).toString()),child:Text('+${x~/10000}만원'))]),
    for(final keys in [['1','2','3'],['4','5','6'],['7','8','9'],['지움','0','⌫']])Row(children:[for(final key in keys) Expanded(child:TextButton(onPressed:busy?null:()=>setState((){if(key=='지움'){digits='';}else if(key=='⌫'){digits=digits.isEmpty?'':digits.substring(0,digits.length-1);}else if(digits.length<10){digits='${digits=='0'?'':digits}$key';}}),child:Padding(padding:const EdgeInsets.symmetric(vertical:12),child:Text(key,style:font(24,weight:600)))))]),
    AppButton(draw?'인출 조건 확인':'상환 충당 동의',onTap:busy||digits.isEmpty?null:prepare),
   ]else...[
    if(done)creditResultIcon(true),
    Row(children:[Expanded(child:creditTitle(rejected?'인증 만료로 거래 종료':state=='PREPARED'&&authorizationReady?'계좌 인증 완료 · 처리 대기':creditStatus(state))),IconButton(tooltip:'거래 상태 새로고침',onPressed:busy?null:refresh,icon:const SizedBox(width:22,height:22,child:AppIcon('refresh',size:22,color:AppColors.pink)))]),
    creditLine('요청 금액',creditWon(creditMap(result!['intent'])['amount'])),
    if(done)...[
     if(!draw)...[creditLine('연체이자 충당',creditWon(booking['overdue_paid'])),creditLine('일반이자 충당',creditWon(booking['normal_paid'])),creditLine('원금 충당',creditWon(booking['principal_paid']))],
     creditLine('남은 원금',creditWon(booking['principal_after'])),
     creditNote(state=='CREDIT_COMMITTED'?'금융 반영은 완료됐으며 은행 결과와 대사 중입니다.':'은행 결과와 금융 반영 대사가 완료됐습니다.'),
     AppButton('확인',onTap:busy?null:()=>run(()async{await widget.api.pending.acknowledge(owner!,result!);if(mounted&&owner==Session.customerId)Navigator.pop(context);})),
    ]else if(rejected)...[
     creditNote('은행이 이 거래의 만료와 미실행을 확인했습니다. 자금 실행 없이 한도 예약을 해제했습니다. 확인 후 새로운 거래를 신청할 수 있습니다.'),
     AppButton('확인',onTap:busy?null:()=>run(()async{await widget.api.pending.acknowledge(owner!,result!);if(mounted&&owner==Session.customerId)Navigator.pop(context);})),
    ]else...[
     if(!draw&&state=='PREPARED')...[
      creditBox([creditLine('확정 예약 연체이자',creditWon(allocation['overdue'])),creditLine('확정 예약 일반이자',creditWon(allocation['normal'])),creditLine('확정 예약 원금',creditWon(allocation['principal']))]),
      creditNote('서버가 예약한 충당 내역을 확인한 뒤 계좌 인증에 동의해 주세요. 실행 전에 조건이 달라지면 다시 동의해야 합니다.'),
     ],
     creditNote(state=='REVIEW_REQUIRED'?'직원의 확인이 필요합니다. 새 거래로 다시 요청하지 마세요.':'기존 요청번호로 처리 결과를 확인합니다. 확인 전 새 요청을 만들지 마세요.'),
     if(state=='PREPARED'&&authorizationExpired)creditNote('이 거래의 인증 유효시간이 지났습니다. 비밀번호를 반복 입력하지 말고 기존 거래 결과 확인과 직원 복구 처리를 요청해 주세요.'),
     if(state=='PREPARED'&&authorizationReady)creditNote('계좌 인증은 완료되었습니다. 은행 거래와 금융 반영이 끝나면 결과가 표시됩니다.'),
     if(!done&&result?['executionEnabled']==false)creditNote('현재 금융 처리 Worker가 비활성화되어 거래를 실행할 수 없습니다. 담당자에게 실행 환경 확인을 요청해 주세요.'),
     if(state=='PREPARED'&&!authorizationReady&&!authorizationExpired)AppButton('계좌 비밀번호 인증',onTap:busy||enteringPassword?null:authorize),
    ],
   ],
   if(busy)const Center(child:CircularProgressIndicator()),
   if(error.isNotEmpty)...[Text(error,style:font(14,color:AppColors.orange)),AppButton('저장된 거래 확인',onTap:busy?null:refresh,kind:'line'),TextButton(onPressed:busy?null:()=>run(()async{await widget.api.pending.clearRejected(owner!);if(mounted)Navigator.pop(context);}),child:const Text('확정 거절된 요청만 입력 다시하기'))],
  ]);
 }
}

class CreditAccountPasswordScreen extends StatefulWidget {
 final String accountLabel;
 const CreditAccountPasswordScreen({super.key,required this.accountLabel});
 @override State<CreditAccountPasswordScreen> createState()=>_CreditAccountPasswordState();
}
class _CreditAccountPasswordState extends State<CreditAccountPasswordScreen> {
 final pin=TextEditingController();
 bool submitted=false;
 @override void dispose(){pin.dispose();super.dispose();}
 void submit(){
  if(submitted||!RegExp(r'^\d{4}$').hasMatch(pin.text))return;
  submitted=true;
  Navigator.of(context).pop(pin.text);
 }
 @override Widget build(BuildContext context)=>creditPage(context,'계좌 비밀번호 인증',[
  creditTitle('연결 계좌 비밀번호를 입력해 주세요.'),
  creditNote(widget.accountLabel),
  TextField(controller:pin,autofocus:true,obscureText:true,enableSuggestions:false,autocorrect:false,maxLength:4,keyboardType:TextInputType.number,inputFormatters:[FilteringTextInputFormatter.digitsOnly],onChanged:(_)=>setState((){}),onSubmitted:(_)=>submit(),decoration:const InputDecoration(labelText:'계좌 비밀번호 4자리')),
  creditNote('계좌 인증 후 기존 요청번호로 거래를 진행합니다.'),
  AppButton('인증하고 계속',onTap:pin.text.length==4&&!submitted?submit:null),
 ]);
}
