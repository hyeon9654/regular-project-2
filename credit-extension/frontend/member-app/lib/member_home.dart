import 'dart:convert';
import 'dart:math';
import 'package:material_ui/material_ui.dart';
import 'package:http/http.dart' as http;
import 'credit_state.dart';
import 'finance_view.dart';
import 'pending_storage_stub.dart' if (dart.library.js_interop) 'pending_storage_web.dart' as storage;

const pink=Color(0xFFD6006F),ink=Color(0xFF111827),sub=Color(0xFF4B5563),line=Color(0xFFE5E7EB);
void main()=>runApp(MaterialApp(title:'Fink!',debugShowCheckedModeBanner:false,theme:ThemeData(fontFamily:'IBM Plex Sans KR',scaffoldBackgroundColor:Colors.white,colorScheme:ColorScheme.fromSeed(seedColor:pink).copyWith(primary:pink),appBarTheme:const AppBarTheme(backgroundColor:Colors.white,foregroundColor:ink,scrolledUnderElevation:0),inputDecorationTheme:InputDecorationTheme(border:OutlineInputBorder(borderRadius:BorderRadius.circular(12),borderSide:const BorderSide(color:line)),contentPadding:const EdgeInsets.all(16)),filledButtonTheme:FilledButtonThemeData(style:FilledButton.styleFrom(minimumSize:const Size(0,48),shape:RoundedRectangleBorder(borderRadius:BorderRadius.circular(12))))),home:const CreditHome()));
class ApiFailure implements Exception {final int status;final String code;ApiFailure(this.status,this.code);}
class CreditHome extends StatefulWidget {const CreditHome({super.key});@override State<CreditHome> createState()=>_CreditState();}
class _CreditState extends State<CreditHome>{
 final password=TextEditingController(),amount=TextEditingController(),payday=TextEditingController(text:'10'),otp=TextEditingController();
 String auth='',csrf='',error='',tab='홈',challenge='',terms='',conditions='',notice='';int epoch=0;bool busy=false;
 List<Map<String,dynamic>> contracts=[],applications=[];Map<String,dynamic>? current,application,pending;dynamic content;
 String get cid=>'${current?['contract_id']??''}';String get aid=>'${application?['application_id']??''}';String get owner=>'${current?['member_id']??''}';
 DateTime get today=>DateTime.now().toUtc().add(const Duration(hours:9));CreditStage get stage=>creditStage(current,application,today);
 Future<dynamic> api(String path,{Object? body,String? key})async{
  final e=epoch,authorization=auth;if(authorization.isEmpty)throw ApiFailure(401,'UNAUTHORIZED');
  if(body!=null){final me=await api('auth');if(e!=epoch)throw ApiFailure(401,'SESSION_CHANGED');csrf=me['csrfToken'];}
  final headers={'Authorization':authorization,'Content-Type':'application/json',if(csrf.isNotEmpty)'X-XSRF-TOKEN':csrf,if(key!=null)'Idempotency-Key':key};
  final uri=Uri.base.resolve('/api/credit/$path');final response=await(body==null?http.get(uri,headers:headers):http.post(uri,headers:headers,body:jsonEncode(body))).timeout(const Duration(seconds:20));
  if(e!=epoch)throw ApiFailure(401,'SESSION_CHANGED');dynamic result;try{result=jsonDecode(response.body);}catch(_){throw ApiFailure(503,'RESULT_UNKNOWN');}
  if(response.statusCode>=400)throw ApiFailure(response.statusCode,result is Map?'${result['code']}':'RESULT_UNKNOWN');return result;
 }
 String friendly(Object e){if(e is ApiFailure){if(e.status==401)return '인증이 만료되었습니다. 다시 연결해 주세요.';if(e.status==403)return '이 요청을 처리할 권한이나 이용 조건을 확인해 주세요.';if(e.status==409)return '이미 진행 중인 신청 또는 거래가 있습니다. 처리 내역을 확인해 주세요.';if(e.status==422)return '한도·채무·계좌 제한 또는 인증 유효시간을 확인해 주세요.';if(e.status==400)return '금액과 입력 내용을 확인해 주세요.';}return '연결 또는 처리 결과를 확인하지 못했습니다. 거래를 다시 입력하기 전에 이전 요청 결과를 확인해 주세요.';}
 Future<void> run(Future<void> Function() fn)async{if(busy)return;final e=epoch;setState((){busy=true;error='';});try{await fn();}catch(x){if(mounted&&e==epoch)setState(()=>error=friendly(x));}finally{if(mounted&&e==epoch)setState(()=>busy=false);}}
 List<Map<String,dynamic>> rows(dynamic value)=>value is List?value.whereType<Map>().map((v)=>Map<String,dynamic>.from(v)).toList():[];
 Future<void> refresh()async{
  final e=epoch;final values=await Future.wait([api('contracts'),api('applications')]);if(e!=epoch)return;
  contracts=rows(values[0]);applications=rows(values[1]);application=applications.firstOrNull;current=contracts.where((c)=>c['status']=='ACTIVE').firstOrNull??contracts.firstOrNull;
  if(cid.isNotEmpty&&current?['status']=='ACTIVE'){final finance=await api('contracts/$cid/finance');if(e!=epoch)return;current={...?current,...Map<String,dynamic>.from(finance)};}
  pending=null;if(owner.isNotEmpty){try{final saved=storage.readPending(owner);if(saved!=null){final p=Map<String,dynamic>.from(jsonDecode(saved));if(p['owner']==owner&&contracts.any((c)=>c['contract_id']==p['contract'])&&['DRAW','REPAY'].contains(p['kind'])&&p['amount'] is int&&p['amount']>0&&p['key'] is String)pending=p;}}catch(_){throw ApiFailure(503,'PENDING_STORAGE_INVALID');}}
  if(mounted)setState((){});
 }
 Future<void> login()async{final e=epoch;auth='Basic ${base64Encode(utf8.encode('customer:${password.text}'))}';try{final me=await api('auth');if(me['authority']!='CREDIT_CUSTOMER')throw ApiFailure(403,'FORBIDDEN');password.clear();await refresh();}catch(_){if(e==epoch)auth='';rethrow;}}
 void logout(){epoch++;setState((){auth='';csrf='';contracts=[];applications=[];current=null;application=null;pending=null;content=null;challenge='';conditions='';terms='';error='';notice='';busy=false;password.clear();otp.clear();amount.clear();tab='홈';});}
 Future<bool> confirm(String title,Widget body)async=>await showDialog<bool>(context:context,builder:(c)=>AlertDialog(title:Text(title),content:SingleChildScrollView(child:body),actions:[TextButton(onPressed:()=>Navigator.pop(c,false),child:const Text('취소')),FilledButton(onPressed:()=>Navigator.pop(c,true),child:const Text('확인'))]))??false;
 Future<void> money(bool draw)async{
  final e=epoch;
  if(pending!=null)throw ApiFailure(409,'PENDING_EXISTS');final n=int.tryParse(amount.text.replaceAll(',',''));if(n==null||n<=0)throw ApiFailure(400,'INVALID_AMOUNT');
  if(!draw){final preview=await api('contracts/$cid/payment-preview',body:{'amount':n,'mode':'GENERAL'});if(!mounted)return;if(!await confirm('상환 충당 내역 확인',FinanceView(value:preview,select:(_){ })))return;}
  else if(!await confirm('인출 요청 확인',Text('${won(n)}을 인출할까요? 실제 이용 조건은 서버에서 다시 확인합니다.')))return;
  if(e!=epoch)return;
  final p={'owner':owner,'contract':cid,'kind':draw?'DRAW':'REPAY','amount':n,'key':List.generate(24,(_)=>Random.secure().nextInt(256).toRadixString(16).padLeft(2,'0')).join()};
  if(owner.isEmpty||!storage.savePending(owner,jsonEncode(p)))throw ApiFailure(503,'PENDING_STORAGE_UNAVAILABLE');pending=p;await recover();
 }
 Future<void> recover()async{
  final e=epoch;final p=pending;if(p==null)return;final draw=p['kind']=='DRAW';
  try{final result=await api('contracts/${p['contract']}/${draw?'drawdowns':'payments'}',body:draw?{'amount':p['amount']}:{'amount':p['amount'],'mode':'GENERAL'},key:p['key']);
   if(result is Map&&result['status']=='SUCCEEDED'){storage.clearPending(owner);pending=null;notice='거래가 정상 처리되었습니다.';content=result;amount.clear();try{await refresh();}catch(_){if(e==epoch)error='거래는 완료되었습니다. 잔액과 이용 내역을 다시 조회해 주세요.';}}
   else{content=result;notice='처리가 아직 확정되지 않았습니다. 같은 요청으로 확인해 주세요.';}
  }on ApiFailure catch(e){if(e.status==400||e.status==422){storage.clearPending(owner);pending=null;notice='이번 요청은 실행되지 않았습니다.';}rethrow;}
 }
 Widget field(TextEditingController c,String label,{bool secret=false,TextInputType? type})=>Padding(padding:const EdgeInsets.only(top:12),child:TextField(controller:c,obscureText:secret,keyboardType:type,decoration:InputDecoration(labelText:label)));
 Widget action(String text,Future<void> Function() fn,{bool outlined=false,bool enabled=true})=>Padding(padding:const EdgeInsets.only(top:10),child:outlined?OutlinedButton(onPressed:busy||!enabled?null:()=>run(fn),child:Text(text)):FilledButton(onPressed:busy||!enabled?null:()=>run(fn),child:Text(text)));
 Widget card(Widget child,{Color color=Colors.white})=>Container(margin:const EdgeInsets.only(bottom:16),padding:const EdgeInsets.all(20),decoration:BoxDecoration(color:color,border:Border.all(color:line),borderRadius:BorderRadius.circular(16)),child:child);
 Widget pair(String label,Object? value)=>Padding(padding:const EdgeInsets.symmetric(vertical:7),child:Row(children:[Expanded(child:Text(label,style:const TextStyle(color:sub,fontSize:14))),Flexible(child:Text('$value',textAlign:TextAlign.right,style:const TextStyle(fontWeight:FontWeight.w600)))]));
 Widget heading(String text)=>Padding(padding:const EdgeInsets.only(top:8,bottom:14),child:Text(text,style:const TextStyle(fontSize:20,fontWeight:FontWeight.w700)));
 Future<void> show(String path)async{final v=await api(path);setState(()=>content=v);}
 Widget home(){
  if([CreditStage.active,CreditStage.overdue,CreditStage.matured].contains(stage))return Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[
   if(stage!=CreditStage.active)card(Text(stage==CreditStage.matured?'만기 이후 추가 인출은 제한됩니다. 남은 채무와 상환 방법을 확인해 주세요.':'미납 내역을 확인해 주세요. 가용 한도가 있어도 추가 인출이 제한될 수 있습니다.'),color:const Color(0xFFFFEDD5)),
   card(Column(crossAxisAlignment:CrossAxisAlignment.start,children:[const Text('Fink! 마이너스통장',style:TextStyle(fontWeight:FontWeight.w600)),const SizedBox(height:24),const Text('사용 가능 한도',style:TextStyle(color:sub)),Text(won(current?['available_limit']),style:const TextStyle(fontSize:34,fontWeight:FontWeight.w800)),const SizedBox(height:16),LinearProgressIndicator(value:utilization(current),color:pink,backgroundColor:const Color(0xFFFFEAF3),minHeight:5),const SizedBox(height:14),pair('사용 원금',won(current?['used_principal'])),pair('총 약정 한도',won(current?['agreed_limit'])),pair('적용 금리',rateText(current?['current_rate']??current?['annual_rate'])),pair('다음 이자 납부일',dateText(current?['next_scheduled_payment_date'])),pair('다음 청구 금액',current?['next_scheduled_amount']==null?'미확정':won(current?['next_scheduled_amount'])),pair('만기일',dateText(current?['effective_maturity']??current?['maturity_date']))])),
   card(Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[heading('필요할 때 사용하고, 자유롭게 상환하세요'),field(amount,'거래 금액 (원)',type:TextInputType.number),Row(children:[Expanded(child:action('인출하기',()=>money(true),enabled:stage==CreditStage.active&&pending==null)),const SizedBox(width:10),Expanded(child:action('상환하기',()=>money(false),outlined:true,enabled:pending==null))])])),
   Row(children:[Expanded(child:action('금융 분석',()async{setState(()=>tab='분석');await show('contracts/$cid/report');},outlined:true)),const SizedBox(width:10),Expanded(child:action('거래 내역',()=>show('contracts/$cid/transactions'),outlined:true))])]);
  return Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[
   const Text('필요한 순간을 위한\nFink! 마이너스통장',style:TextStyle(fontSize:28,height:1.4,fontWeight:FontWeight.w800)),const SizedBox(height:12),const Text('한도 내에서 사용하고, 상환한 원금만큼 한도를 다시 이용하세요.',style:TextStyle(color:sub,height:1.7)),const SizedBox(height:24),
   card(Column(children:[pair('약정 한도','50만 원 ~ 3,000만 원'),pair('기본 기간','활성화일부터 1년'),pair('정상 연이율','0% ~ 12%'),pair('이자 납부일','매월 1~28일 선택'),pair('중도상환수수료','없음')])),
   if(stage==CreditStage.none||stage==CreditStage.rejected)...[if(stage==CreditStage.rejected)card(const Text('심사 결과가 안내되었습니다. 신청 내역을 확인하고 필요하면 다시 신청할 수 있습니다.')),card(Column(children:[heading('희망 조건을 알려주세요'),field(amount,'희망 한도 (10만 원 단위)',type:TextInputType.number),field(payday,'이자 납부일 (1~28일)',type:TextInputType.number),action('한도대출 신청하기',()async{final n=int.tryParse(amount.text);final d=int.tryParse(payday.text);if(n==null||n<500000||n>30000000||n%100000!=0||d==null||d<1||d>28)throw ApiFailure(400,'INVALID_INPUT');await api('applications',body:{'requestedLimit':n,'paymentDay':d});notice='신청이 접수되었습니다.';await refresh();})]))],
   if(stage==CreditStage.submitted)card(Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[const Icon(Icons.fact_check_outlined,size:44,color:pink),heading('직원이 신청 내용을 확인하고 있어요'),const Text('심사가 완료되면 승인 조건이나 결과를 확인할 수 있습니다.'),pair('희망 한도',won(application?['requested_limit'])),pair('선택 납부일','매월 ${application?['payment_day']}일'),action('심사 상태 새로고침',refresh,outlined:true)])),
   if(stage==CreditStage.approved||stage==CreditStage.agreed)agreement(),
   if(stage==CreditStage.closed)card(Column(children:[heading('계약이 종료되었습니다'),const Text('지난 금융 내역은 보존됩니다.'),action('계약 내역 확인',()async{setState(()=>tab='이자·계약');},outlined:true)]))]);
 }
 Widget agreement()=>card(Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[heading(stage==CreditStage.approved?'승인된 조건을 확인해 주세요':'인증을 완료해 주세요'),pair('승인 한도',won(application?['approved_limit'])),pair('약정 금리',rateText(application?['approved_rate'])),
  action('승인 조건·약관 확인',()async{final a=await api('applications/$aid/conditions');final t=await api('terms');conditions=a['conditions_version'];if(t is! List||t.isEmpty)throw ApiFailure(503,'TERMS_UNAVAILABLE');terms=t.first['terms_version'];content={'conditions':a,'terms':t};},outlined:true),
  if(stage==CreditStage.approved)action('조건과 약관에 동의하기',()async{if(conditions.isEmpty||terms.isEmpty)throw ApiFailure(400,'READ_TERMS_FIRST');if(!await confirm('약정 동의',const Text('조회한 승인 조건과 약관을 읽고 동의합니까?')))return;await api('applications/$aid/consent',body:{'conditionsVersion':conditions,'termsVersion':terms,'agree':true});await refresh();}),
  if(stage==CreditStage.agreed)...[action('인증번호 요청',()async{final r=await api('applications/$aid/otp',body:{});challenge=r['challenge_id'];conditions=application?['conditions_version']??conditions;notice='인증번호가 요청되었습니다. 로컬 시연은 전용 도구로 확인해 주세요.';}),field(otp,'인증번호 6자리',type:TextInputType.number),action('인증번호 확인',()async{await api('applications/$aid/otp/verify',body:{'challengeId':challenge,'code':otp.text});otp.clear();notice='인증이 확인되었습니다.';}),action('약정 완료하기',()async{await api('applications/$aid/activate',body:{'challengeId':challenge,'conditionsVersion':conditions});await refresh();})]]));
 Widget management()=>Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[heading('이자와 계약 관리'),if(cid.isEmpty)card(const Text('계약이 준비되면 이자와 납부 내역을 확인할 수 있습니다.'))else...[
  card(Column(children:[for(final e in {'invoices':'이자 청구·미납 내역','payments':'납부·상환 내역','rates':'금리 변경 이력','extensions':'만기 연장 진행 내역','closure':'최종 정산·종료 상태'}.entries)ListTile(title:Text(e.value),trailing:const Icon(Icons.chevron_right),onTap:busy?null:()=>run(()=>show('contracts/$cid/${e.key}')))])),
  action('만기 연장 심사 신청',()async{if(await confirm('만기 연장 신청',const Text('직원 재심사를 신청합니다. 승인과 고객 동의 전에는 만기가 바뀌지 않습니다.'))){content=await api('contracts/$cid/extensions',body:{});}},outlined:true),
  action('최종 정산 후 계약 종료 요청',()async{if(await confirm('계약 종료 요청',const Text('원금·이자 정산이 필요하며 요청 이후 추가 인출이 제한됩니다.'))){content=await api('contracts/$cid/closure',body:{});await refresh();}},outlined:true)]]);
 Widget analysis()=>Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[heading('나의 금융 리포트'),card(const Text('확인된 자금 흐름과 여신 이용 이력으로 분석합니다. 합성 데이터 기반 교육용 모델이며 실제 신용평가나 연체 확률 보증이 아닙니다.',style:TextStyle(height:1.7,color:sub))),if(cid.isEmpty)const Text('이용 이력이 쌓이면 금융 리포트를 확인할 수 있습니다.')else...[
 action('최신 금융 리포트',()=>show('contracts/$cid/report'),outlined:true),action('분석 요청',()async{content=await api('contracts/$cid/analyses',body:{'asOf':today.toIso8601String().substring(0,10)},key:List.generate(24,(_)=>Random.secure().nextInt(256).toRadixString(16)).join());}),action('지난 분석 내역',()=>show('contracts/$cid/analyses'),outlined:true)]]);
 void select(Map<String,dynamic> row){if(row['extension_id']!=null){run(()=>extensionFlow(row));}else{setState(()=>content=row);}}
 Future<void> extensionFlow(Map<String,dynamic> row)async{
  final id=row['extension_id'],version=row['conditions_version'];if(row['status']!='APPROVED'&&row['status']!='AGREED'){setState(()=>content=row);return;}
  if(row['status']=='APPROVED'){if(!await confirm('연장 조건에 동의',FinanceView(value:row,select:(_){ })))return;await api('extensions/$id/consent',body:{'conditionsVersion':version,'agree':true});}
  final r=await api('extensions/$id/otp',body:{});challenge=r['challenge_id'];otp.clear();if(!mounted)return;if(!await confirm('연장 인증번호 확인',field(otp,'인증번호',type:TextInputType.number)))return;
  await api('extensions/$id/otp/verify',body:{'challengeId':challenge,'code':otp.text});otp.clear();content=await api('extensions/$id/activate',body:{'challengeId':challenge,'conditionsVersion':version});await refresh();
 }
 @override void dispose(){for(final c in [password,amount,payday,otp]){c.dispose();}super.dispose();}
 @override Widget build(BuildContext context)=>Center(child:ConstrainedBox(constraints:const BoxConstraints(maxWidth:520),child:Scaffold(appBar:AppBar(title:Image.asset('assets/fink-logo.png',height:26),actions:[if(auth.isNotEmpty)TextButton.icon(onPressed:busy?null:()=>run(refresh),icon:const Icon(Icons.refresh,size:18),label:const Text('새로고침')),if(auth.isNotEmpty)TextButton(onPressed:logout,child:const Text('로그아웃'))]),
 body:Center(child:ConstrainedBox(constraints:const BoxConstraints(maxWidth:520),child:ListView(padding:const EdgeInsets.fromLTRB(22,16,22,28),children:[const Text('마이너스통장',style:TextStyle(fontSize:16,fontWeight:FontWeight.w600)),const SizedBox(height:18),
  if(auth.isEmpty)card(Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[heading('Fink! 금융 연결'),const Text('이 화면은 독립 로컬 시연입니다. 기존 Fink! 앱 통합 후에는 기존 로그인 상태를 그대로 사용합니다.',style:TextStyle(color:sub,height:1.7)),field(password,'시연 고객 비밀번호',secret:true),action('시연 환경 연결',login)]))else...[
   Row(children:[Expanded(child:Text(tab=='홈'?'필요할 때, 든든하게':tab,style:const TextStyle(color:sub))),Chip(label:Text(stageLabels[stage]!))]),const SizedBox(height:16),
   if(pending!=null)card(Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[heading('처리 결과를 먼저 확인해 주세요'),const Text('이전 요청이 보관되어 있습니다. 같은 요청 키로 결과를 확인하며 새 거래는 잠시 제한합니다.'),action('이전 요청 결과 확인',recover)]),color:const Color(0xFFFFEDD5)),
   if(tab=='홈')home()else if(tab=='이자·계약')management()else analysis()],
  if(busy)const Padding(padding:EdgeInsets.all(12),child:LinearProgressIndicator()),if(notice.isNotEmpty)Padding(padding:const EdgeInsets.only(top:16),child:Text(notice,style:const TextStyle(color:Color(0xFF0C6B5E)))),
  if(error.isNotEmpty)card(Column(children:[Text(error,style:const TextStyle(color:Color(0xFF991B1B),height:1.6)),if(auth.isNotEmpty)action('조회 다시 시도',refresh,outlined:true)]),color:const Color(0xFFFEE2E2)),
  if(content!=null)...[heading('상세 내역'),card(FinanceView(value:content,select:select))],const SizedBox(height:20),const Text('교육용 금융 상품 · 운영 자금·FDS·SMS 통합은 승인 대기입니다.',style:TextStyle(fontSize:12,color:sub,height:1.7))
 ]))),bottomNavigationBar:auth.isEmpty?null:NavigationBar(backgroundColor:Colors.white,indicatorColor:const Color(0xFFFFEAF3),selectedIndex:['홈','이자·계약','분석'].indexOf(tab),onDestinationSelected:(i)=>setState((){tab=['홈','이자·계약','분석'][i];content=null;notice='';}),destinations:const[NavigationDestination(icon:Icon(Icons.home_outlined),label:'홈'),NavigationDestination(icon:Icon(Icons.receipt_long_outlined),label:'이자·계약'),NavigationDestination(icon:Icon(Icons.bar_chart_outlined),label:'분석')]))));
}
String won(Object? value){final n=num.tryParse('$value');if(n==null)return '미확정';return '${n.toStringAsFixed(0).replaceAllMapped(RegExp(r'\B(?=(\d{3})+(?!\d))'),(_)=>',')}원';}
String rateText(Object? value){final raw=value is Map?value['annual_rate']:value;final n=num.tryParse('$raw');return n==null?'미확정':'연 ${(n*100).toStringAsFixed(2)}%';}
String dateText(Object? value)=>value==null?'미확정':'$value'.split('T').first;
double utilization(Map<String,dynamic>? m){final a=num.tryParse('${m?['agreed_limit']}'),p=num.tryParse('${m?['used_principal']}');return a==null||p==null||a<=0?0:(p/a).clamp(0,1).toDouble();}
