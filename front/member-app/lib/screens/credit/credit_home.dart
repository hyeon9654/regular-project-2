import '../../api/account_api.dart';
import '../../api/client.dart';
import '../../api/credit_api.dart';
import '../../data/models.dart';
import '../../data/session.dart';
import '../../common/ui.dart';
import '../../common/colors.dart';
import '../../common/font.dart';
import '../../common/buttons.dart';
import '../../common/icons.dart';
import '../../common/go.dart';
import '../account/open_product.dart';
import 'credit_widgets.dart';
import 'credit_money.dart';
import 'credit_manage.dart';

class CreditHomeScreen extends StatefulWidget {
 final CreditApi? api;
 const CreditHomeScreen({super.key,this.api});
 @override State<CreditHomeScreen> createState()=>_CreditHomeState();
}
class _CreditHomeState extends State<CreditHomeScreen> {
 late final CreditApi api=widget.api??CreditApi();
 List<CreditRow> applications=[],contracts=[],invoices=[];List<Account> accounts=[];
 CreditRow? contract,pending;String error='';bool loading=true;int generation=0;
 @override void initState(){super.initState();Session.authenticationChanges.addListener(changed);load();}
 @override void dispose(){generation++;Session.authenticationChanges.removeListener(changed);super.dispose();}
 void changed(){generation++;if(!mounted)return;setState((){applications=[];contracts=[];invoices=[];accounts=[];contract=null;pending=null;error='';loading=false;});if(Session.customerId!=null)load();}
 Future<void> load()async{
  final ticket=++generation,epoch=Session.authEpoch;bool current()=>mounted&&ticket==generation&&epoch==Session.authEpoch;
  setState((){loading=true;error='';});
  try{
   final values=await Future.wait([api.list('/applications'),api.list('/contracts')]);
   final owned=await AccountApi(connection:api.connection,useServer:true).readAccounts();
   final saved=await api.saved();
   if(!current())return;
   final active=values[1].where((r)=>r['status']=='ACTIVE').toList();CreditRow? c=active.isEmpty?null:await api.object('/contracts/${active.first['contract_id']}');
   final bills=c==null?<CreditRow>[]:await api.list('/contracts/${c['contract_id']}/invoices');
   if(!current())return;
   setState((){applications=values[0];contracts=values[1];accounts=owned;pending=saved;contract=c;invoices=bills;loading=false;});
  }on ApiError catch(e){if(current())setState((){error=e.message;loading=false;});}catch(_){if(current())setState((){error='연결 상태를 확인하고 다시 조회해 주세요.';loading=false;});}
 }
 Future<void> open(Widget screen)async{await Go.to(context,screen);if(mounted&&Session.customerId!=null)await load();}
 CreditRow? get application {final open=applications.where((r)=>['SUBMITTED','APPROVED','AGREED'].contains(r['status'])).toList();return open.isEmpty?(applications.isEmpty?null:applications.first):open.first;}
 String accountLabel(CreditRow c){final id=c['external_account_id'];final found=accounts.where((a)=>a.id==id).toList();return found.isEmpty?'연결 계좌는 거래 전 서버에서 확인합니다.':found.first.no;}
 @override Widget build(BuildContext context){
  final c=contract,a=application;
  return creditPage(context,'마이너스통장',[
   if(loading)const Center(child:CircularProgressIndicator()),
   if(error.isNotEmpty)...[Text(error,style:font(14,color:AppColors.orange)),AppButton('다시 조회',onTap:loading?null:load,kind:'line')],
   if(pending!=null)...[creditBox([creditTitle('확인할 거래가 있습니다'),creditNote('이전 요청의 결과를 확인하기 전 새 거래를 진행하지 마세요.'),const SizedBox(height:12),AppButton('기존 거래 확인',onTap:()=>open(CreditMoneyScreen(api:api,contract:contract??{'contract_id':pending!['contract']},kind:pending!['kind'],accountLabel:contract==null?'연결 계좌 확인 중':accountLabel(contract!),recover:true)))])],
   if(c!=null)...dashboard(c)
   else if(a!=null&&['SUBMITTED','APPROVED','AGREED'].contains(a['status']))...[
    creditTitle(creditStatus(a['status'])),creditBox([creditLine('희망 한도',creditWon(a['requested_limit'])),creditLine('납부일','매월 ${a['payment_day']}일'),if(a['approved_limit']!=null)creditLine('승인 한도',creditWon(a['approved_limit'])),if(a['approved_rate']!=null)creditLine('승인 연이율','${(num.parse(a['approved_rate'].toString())*100).toStringAsFixed(2)}%')]),
    creditNote(a['status']=='SUBMITTED'?'직원이 신청 내용을 확인하고 있습니다. 승인 결과는 다시 조회하면 확인할 수 있습니다.':'승인된 조건을 확인하고 약관 동의와 본인 인증을 완료해 주세요.'),
    if(a['status']!='SUBMITTED')AppButton('승인 조건 및 약정 확인',onTap:()=>open(CreditAgreementScreen(api:api,application:a))),
    AppButton('진행 상태 새로고침',onTap:load,kind:'line'),
   ]else...[
    if(a?['status']=='REJECTED')creditBox([creditTitle('신청이 반려되었습니다'),creditNote('상세 심사 이력을 확인해 주세요.'),TextButton(onPressed:()=>open(CreditDataScreen(api:api,title:'심사 결과',path:'/applications/${a!['application_id']}/reviews')),child:const Text('심사 결과 보기'))]),
    Text('Fink! CREDIT LINE',style:font(13,weight:700,color:AppColors.pink)),
    Text('필요할 때 꺼내 쓰고,\n여유가 생기면 갚으세요.',style:font(29,weight:700)),
    creditNote('사용한 금액과 기간만큼 이자를 부담하는 한도대출 상품입니다.'),
    const CreditIllustration(),
    creditBox([creditLine('최대 약정 한도','3,000만원'),creditLine('기본 계약 기간','1년'),creditLine('이자','사용 금액과 기간 기준'),creditLine('원금 상환','상환한 원금만큼 한도 복원'),creditLine('금융 관리','AI 금융 분석')]),
    creditNote('실제 한도와 금리는 심사 및 약정 결과로 결정됩니다. 연체·만기·이용 제한 시 추가 인출이 제한됩니다.'),
    AppButton('내 한도 알아보기',onTap:loading||error.isNotEmpty?null:()=>open(CreditApplicationScreen(api:api,accounts:accounts))),
    if(contracts.isNotEmpty)TextButton(onPressed:()=>open(CreditDataScreen(api:api,title:'계약 이력',path:'/contracts')),child:const Text('이전 계약 확인')),
   ],
  ]);
 }
 List<Widget> dashboard(CreditRow c){
  final limit=num.tryParse('${c['agreed_limit']}')??0,principal=num.tryParse('${c['used_principal']}')??0;
  final utilization=limit>0?(principal/limit).clamp(0.0,1.0):0.0;
  final rate=c['applied_annual_rate']??c['annual_rate'];
  final unpaid=invoices.fold<num>(0,(s,r)=>s+(num.tryParse('${r['normal_unpaid']}')??0)+(num.tryParse('${r['overdue_unpaid']}')??0));
  final outstanding=invoices.where((r)=>(num.tryParse('${r['normal_unpaid']}')??0)+(num.tryParse('${r['overdue_unpaid']}')??0)>0).toList();
  return [
   Container(padding:const EdgeInsets.all(24),decoration:BoxDecoration(color:AppColors.pink,borderRadius:BorderRadius.circular(22)),child:Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[Text('사용 가능한 한도',style:font(14,color:Colors.white)),const SizedBox(height:8),Text(creditWon(c['available_limit']),style:font(32,weight:700,color:Colors.white)),const SizedBox(height:20),Text('총 승인 한도 ${creditWon(c['agreed_limit'])}',style:font(14,color:Colors.white)),const SizedBox(height:5),Text('현재 이용 원금 ${creditWon(c['used_principal'])}',style:font(14,color:Colors.white)),const SizedBox(height:15),LinearProgressIndicator(value:utilization,color:Colors.white,backgroundColor:Colors.white.withValues(alpha:.25),minHeight:6),const SizedBox(height:8),Text('한도 사용률 ${(utilization*100).toStringAsFixed(1)}%',style:font(12,color:Colors.white))])),
   creditNote('진행 중 거래의 예약이 있으면 실제 실행 가능액은 달라질 수 있습니다. 최종 조건은 서버가 확인합니다.'),
   Row(children:[Expanded(child:AppButton('인출하기',onTap:pending!=null||c['closure_status']!=null?null:()=>open(CreditMoneyScreen(api:api,contract:c,kind:'DRAW',accountLabel:accountLabel(c))))),const SizedBox(width:12),Expanded(child:AppButton('상환하기',kind:'line',onTap:pending!=null?null:()=>open(CreditMoneyScreen(api:api,contract:c,kind:'GENERAL',accountLabel:accountLabel(c)))))]),
   creditBox([creditLine('연결 계좌',accountLabel(c)),creditLine('적용 연이율',rate==null?'미확정':'${(num.parse('$rate')*100).toStringAsFixed(2)}%'),creditLine('누적 계산 이자',creditWon(c['calculated_interest_total'])),creditLine('이자 납부일','매월 ${c['payment_day']}일'),creditLine('미납 청구액',creditWon(unpaid)),creditLine('확정 납부기일',outstanding.isEmpty?'확정 청구 없음':creditDate(outstanding.first['effective_due']??outstanding.first['due_date'])),creditLine('차기 청구액','미확정'),creditLine('만기일',creditDate(c['effective_maturity']??c['maturity_date'])),if(c['closure_status']!=null)creditLine('종료 정산',creditStatus(c['closure_status']))]),
   creditNote('미납·만기 및 FDS 제한 여부는 거래 시 최신 상태로 검증합니다. 가용 한도가 있어도 인출이 제한될 수 있습니다.'),
   for(final item in [('나의 금융 분석',()=>CreditAnalysisScreen(api:api,contract:c)),('이자 및 납부 내역',()=>CreditDataScreen(api:api,title:'이자·납부 내역',path:'/contracts/${c['contract_id']}/invoices',otherPaths:['/contracts/${c['contract_id']}/daily-interest','/contracts/${c['contract_id']}/payments'])),('자동 이자 납부',()=>CreditMandateScreen(api:api,contract:c)),('계약 및 이용 내역',()=>CreditDataScreen(api:api,title:'계약·이용 내역',path:'/contracts/${c['contract_id']}/transactions',otherPaths:['/contracts/${c['contract_id']}/rates'])),('계약 연장 및 종료',()=>CreditLifecycleScreen(api:api,contract:c))])
    ListTile(contentPadding:const EdgeInsets.symmetric(horizontal:4),title:Text(item.$1,style:font(16,weight:600)),trailing:creditChevron(),onTap:()=>open(item.$2())),
   TextButton(onPressed:load,child:const Text('금융 정보 새로고침')),
  ];
 }
}

class CreditApplicationScreen extends StatefulWidget {
 final CreditApi api;final List<Account> accounts;
 const CreditApplicationScreen({super.key,required this.api,required this.accounts});
 @override State<CreditApplicationScreen> createState()=>_ApplicationState();
}
class _ApplicationState extends State<CreditApplicationScreen>{
 final amount=TextEditingController(),day=TextEditingController();int? selected;bool busy=false;String error='';
 @override void dispose(){amount.dispose();day.dispose();super.dispose();}
 Future<void> submit()async{final n=int.tryParse(amount.text),d=int.tryParse(day.text);if(selected==null||n==null||n<500000||n>30000000||n%100000!=0||d==null||d<1||d>28){setState(()=>error='계좌를 선택하고 50만~3,000만원(10만원 단위), 납부일 1~28일을 입력해 주세요.');return;}final epoch=Session.authEpoch;setState(()=>busy=true);try{await widget.api.send('/applications',{'requestedLimit':n,'paymentDay':d,'accountId':selected});if(mounted&&epoch==Session.authEpoch)Navigator.pop(context);}on ApiError catch(e){if(mounted&&epoch==Session.authEpoch)setState(()=>error=e.message);}finally{if(mounted&&epoch==Session.authEpoch)setState(()=>busy=false);}}
 @override Widget build(BuildContext context)=>creditPage(context,'한도 알아보기',[
  creditTitle('연결 계좌와 희망 조건을\n확인해 주세요.'),creditNote('승인 한도와 금리는 심사 후 안내됩니다.'),
  if(widget.accounts.isEmpty)...[creditNote('보유 계좌가 없습니다. 기존 Fink 계좌를 먼저 개설해 주세요.'),AppButton('계좌 개설하기',onTap:()=>Go.to(context,const OpenProductScreen()))]
  else DropdownButtonFormField<int>(initialValue:selected,isExpanded:true,icon:const AppIcon('down',size:18,stroke:2,color:AppColors.sub),decoration:const InputDecoration(labelText:'내 연결 계좌'),items:[for(final a in widget.accounts)DropdownMenuItem(value:a.id,child:Text(a.no))],onChanged:busy?null:(v)=>setState(()=>selected=v)),
  TextField(controller:amount,keyboardType:TextInputType.number,decoration:const InputDecoration(labelText:'희망 한도 (원)',hintText:'500,000 ~ 30,000,000',helperText:'10만원 단위')),
  TextField(controller:day,keyboardType:TextInputType.number,decoration:const InputDecoration(labelText:'매월 이자 납부일',helperText:'1일 ~ 28일')),
  if(error.isNotEmpty)Text(error,style:font(14,color:AppColors.orange)),if(busy)const Center(child:CircularProgressIndicator()),AppButton('자격 확인 및 신청',onTap:busy||widget.accounts.isEmpty?null:submit),
 ]);
}

class CreditAgreementScreen extends StatefulWidget {
 final CreditApi api;final CreditRow application;
 const CreditAgreementScreen({super.key,required this.api,required this.application});
 @override State<CreditAgreementScreen> createState()=>_AgreementState();
}
class _AgreementState extends State<CreditAgreementScreen>{
 CreditRow? terms;String error='',challenge='';bool agreed=false,consented=false,verified=false,busy=false;final code=TextEditingController();late final int epoch=Session.authEpoch;
 String get path=>'/applications/${widget.application['application_id']}';
 @override void initState(){super.initState();run(()async{
  terms=await widget.api.object('$path/terms');
  consented=creditMap(terms!['conditions'])['status']=='AGREED';
  final pending=terms!['otpChallenge'];
  if(pending is Map && pending['challengeId'] is String){challenge=pending['challengeId'] as String;}
 });}
 @override void dispose(){code.clear();code.dispose();super.dispose();}
 Future<void> run(Future<void> Function() action)async{if(busy||epoch!=Session.authEpoch)return;setState((){busy=true;error='';});try{await action();}on ApiError catch(e){if(mounted&&epoch==Session.authEpoch)setState(()=>error=e.message);}finally{if(mounted&&epoch==Session.authEpoch)setState(()=>busy=false);}}
 @override Widget build(BuildContext context){final a=terms==null?widget.application:creditMap(terms!['conditions']);final rows=terms==null?<CreditRow>[]:creditRows(terms!['terms']);final term=rows.isEmpty?null:rows.last;
  return creditPage(context,'약정 및 본인 인증',[
   creditTitle('승인된 조건을 확인해 주세요.'),creditBox([creditLine('승인 한도',creditWon(a['approved_limit'])),creditLine('승인 연이율',a['approved_rate']==null?'미확정':'${(num.parse('${a['approved_rate']}')*100).toStringAsFixed(2)}%'),creditLine('계약 기간','활성화일부터 1년')]),
   if(term!=null)...[Text('${term['body']}',style:font(14)),CheckboxListTile(value:agreed,onChanged:busy?null:(v)=>setState(()=>agreed=v??false),title:const Text('약관과 승인 조건을 확인하고 동의합니다.'),controlAffinity:ListTileControlAffinity.leading,contentPadding:EdgeInsets.zero),AppButton('약정 동의',onTap:busy||!agreed?null:()=>run(()async{await widget.api.post('$path/consents',{'conditionsVersion':a['conditions_version'],'termsVersion':term['terms_version'],'agree':true});consented=true;verified=false;}))],
   if(consented)...[creditNote('등록된 연락처로 여신 약정 목적의 인증번호를 요청합니다.'),AppButton('SMS 인증번호 요청',onTap:busy?null:()=>run(()async{final r=await widget.api.send('$path/otp/challenges');challenge=r['challengeId'].toString();verified=false;}),kind:'line')],
   if(challenge.isNotEmpty)...[TextField(controller:code,maxLength:6,keyboardType:TextInputType.number,decoration:const InputDecoration(labelText:'문자로 받은 인증번호 6자리')),AppButton('인증번호 확인',onTap:busy?null:()=>run(()async{await widget.api.post('$path/otp/verify',{'challengeId':challenge,'code':code.text});verified=true;code.clear();}))],
   if(verified)AppButton('계약 활성화',onTap:busy?null:()=>run(()async{await widget.api.post('/contracts/${a['pending_contract_id']}/activate',{'challengeId':challenge,'conditionsVersion':a['conditions_version']});if(mounted&&epoch==Session.authEpoch)Navigator.pop(context);})),
   if(busy)const Center(child:CircularProgressIndicator()),if(error.isNotEmpty)...[Text(error,style:font(14,color:AppColors.orange)),if(terms==null)TextButton(onPressed:()=>run(()async{terms=await widget.api.object('$path/terms');}),child:const Text('조건 다시 조회'))],
  ]);
 }
}
