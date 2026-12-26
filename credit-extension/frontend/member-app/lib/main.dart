import 'dart:convert';
import 'dart:math';
import 'package:material_ui/material_ui.dart';
import 'package:http/http.dart' as http;
import 'finance_view.dart';

void main() => runApp(MaterialApp(title:'Fink!',debugShowCheckedModeBanner:false,
 theme:ThemeData(fontFamily:'IBM Plex Sans KR',scaffoldBackgroundColor:Colors.white,
 colorScheme:ColorScheme.fromSeed(seedColor:const Color(0xFFD6006F)).copyWith(primary:const Color(0xFFD6006F)),appBarTheme:const AppBarTheme(backgroundColor:Colors.white),filledButtonTheme:FilledButtonThemeData(style:FilledButton.styleFrom(shape:RoundedRectangleBorder(borderRadius:BorderRadius.circular(12))))),home:const CreditHome()));

// Credentials stay in this widget's memory; never persisted or placed in a URL.
class CreditHome extends StatefulWidget {const CreditHome({super.key});@override State<CreditHome> createState()=>_CreditState();}
class _CreditState extends State<CreditHome>{
 final user=TextEditingController(text:'customer'),password=TextEditingController();
 final amount=TextEditingController(),day=TextEditingController(text:'10');
 String auth='',csrf='',error='',contract='',tab='홈',application='',conditions='',terms='',challenge='',extension='';bool busy=false;dynamic data;
 final otp=TextEditingController();
 final Map<String,String> keys={};
 String lastPath='';Object? lastBody;
 void select(Map<String,dynamic> row){setState((){if(row['extension_id']!=null){extension=row['extension_id'];conditions=row['conditions_version']??'';}else if(row['application_id']!=null){application=row['application_id'];conditions=row['conditions_version']??'';}if(row['contract_id']!=null)contract=row['contract_id'];data=row;});}
 String key(String path,Object body)=>keys.putIfAbsent('$path:${jsonEncode(body)}',()=>List.generate(24,(_)=>Random.secure().nextInt(256).toRadixString(16).padLeft(2,'0')).join());
 Future<dynamic> api(String path,{Object? body,bool financial=false}) async {
  if(body!=null){final me=await api('auth');csrf=me['csrfToken'];}
  final headers={'Authorization':auth,'Content-Type':'application/json',if(csrf.isNotEmpty)'X-XSRF-TOKEN':csrf};
  if(financial){headers['Idempotency-Key']=key(path,body!);lastPath=path;lastBody=body;}
  final uri=Uri.base.resolve('/api/credit/$path');
  final response=await (body==null?http.get(uri,headers:headers):http.post(uri,headers:headers,body:jsonEncode(body))).timeout(const Duration(seconds:20));
  final value=jsonDecode(response.body);
  if(response.statusCode>=400)throw Exception('${value['code']}: ${value['message']}');
  return value;
 }
 Future<void> run(Future<dynamic> Function() action) async {if(busy)return;setState((){busy=true;error='';});try{final result=await action();if(mounted)setState(()=>data=result);}catch(e){if(mounted)setState(()=>error='${e.toString()}\n응답이 미확정이면 같은 조건과 키를 유지해 결과를 확인하세요.');}finally{if(mounted)setState(()=>busy=false);}}
 Future<void> login() async {auth='Basic ${base64Encode(utf8.encode('${user.text}:${password.text}'))}';try{final me=await api('auth');if(me['authority']!='CREDIT_CUSTOMER')throw Exception('고객 계정이 필요합니다.');csrf=me['csrfToken'];password.clear();return;}catch(e){auth='';rethrow;}}
 Widget input(TextEditingController c,String label,{bool secret=false})=>Padding(padding:const EdgeInsets.symmetric(vertical:8),child:TextField(controller:c,obscureText:secret,decoration:InputDecoration(labelText:label,border:const OutlineInputBorder())));
 Widget button(String label,Future<dynamic> Function() fn)=>Padding(padding:const EdgeInsets.all(4),child:FilledButton(onPressed:busy?null:()=>run(fn),child:Text(label)));
 Future<bool> confirm(String text) async=>await showDialog<bool>(context:context,builder:(c)=>AlertDialog(title:const Text('거래 확인'),content:Text(text),actions:[TextButton(onPressed:()=>Navigator.pop(c,false),child:const Text('취소')),FilledButton(onPressed:()=>Navigator.pop(c,true),child:const Text('확인'))]))??false;
 Future<dynamic> money(bool draw)async{final n=int.tryParse(amount.text);if(n==null||n<=0)throw Exception('양의 정수 금액을 입력하세요.');final path='contracts/$contract/${draw?'drawdowns':'payments'}';final body=draw?{'amount':n}:{'amount':n,'mode':'GENERAL'};if(!draw){final preview=await api('contracts/$contract/payment-preview',body:body);if(!await confirm('예상 충당(확정 아님): ${jsonEncode(preview)}'))return data;}else if(!await confirm('$n 원 인출을 요청합니다.')){return data;}return api(path,body:body,financial:true);}
 @override void dispose(){for(final c in [user,password,amount,day,otp]){c.dispose();}super.dispose();}
 @override Widget build(BuildContext context)=>Scaffold(appBar:AppBar(title:const Text('Fink!  마이너스통장'),actions:[if(auth.isNotEmpty)TextButton(onPressed:busy?null:()=>setState((){auth='';csrf='';data=null;keys.clear();contract='';}),child:const Text('로그아웃'))]),body:Center(child:ConstrainedBox(constraints:const BoxConstraints(maxWidth:520),child:ListView(padding:const EdgeInsets.all(24),children:[
 const Text('독립 교육용 서비스 · 운영 인증/FDS/SMS 미연동'),
 if(auth.isEmpty)...[input(user,'고객 계정'),input(password,'비밀번호',secret:true),button('로그인',()async{await login();return api('contracts');})]
 else ...[Wrap(children:[button('내 계약',()=>api('contracts')),button('내 신청',()=>api('applications'))]),
 TextField(decoration:const InputDecoration(labelText:'계약 식별자 (내 계약에서 확인)'),onChanged:(v)=>contract=v.trim()),
 if(tab=='홈')...[
 button('계약 / 한도 / 만기 조회',()=>api('contracts/$contract/finance')),
 input(amount,'금액 (원)'),input(day,'이자 납부일 (1~28)'),
 button('신청',()async{final n=int.tryParse(amount.text);final d=int.tryParse(day.text);if(n==null||n<500000||n>30000000||n%100000!=0||d==null||d<1||d>28)throw Exception('신청 금액과 납부일을 확인하세요.');return api('applications',body:{'requestedLimit':n,'paymentDay':d});}),
 button('인출',()=>money(true)),button('일반 상환',()=>money(false)),
 if(lastPath.isNotEmpty)button('이전 요청 결과 확인 (같은 키)',()=>api(lastPath,body:lastBody,financial:true)),
 button('새 거래 시작',()async{if(await confirm('이전 요청 결과를 확인했습니까? 새 거래는 별도 지급될 수 있습니다.'))keys.clear();return data;})],
 if(tab=='이자·계약')...[
 Wrap(children:[for(final e in {'invoices':'이자 청구','payments':'납부','rates':'금리 이력','transactions':'거래 이력','extensions':'연장 현황'}.entries)button(e.value,()=>api('contracts/$contract/${e.key}'))]),
 button('만기 연장 신청',()async=>await confirm('직원 재심사를 위한 연장 신청을 제출합니까?')?api('contracts/$contract/extensions',body:{}):data),
 button('최종 정산·종료 요청',()async=>await confirm('종료 요청 후 인출이 제한되며 정산 완료 전에는 종료되지 않습니다.')?api('contracts/$contract/closure',body:{}):data)],
 if(tab=='이자·계약')...[
 button('종료 정산 결과',()=>api('contracts/$contract/closure')),
 Text('선택된 연장 신청: $extension'),
 button('연장 조건 동의',()async=>await confirm('선택한 연장 승인 조건을 확인하고 동의합니까?')?api('extensions/$extension/consent',body:{'conditionsVersion':conditions,'agree':true}):data),
 button('연장 인증번호 요청',()async{final r=await api('extensions/$extension/otp',body:{});challenge=r['challenge_id'];return r;}),
 input(otp,'연장 인증번호'),button('연장 인증 확인',()async{final r=await api('extensions/$extension/otp/verify',body:{'challengeId':challenge,'code':otp.text});otp.clear();return r;}),
 button('연장 약정 확정',()=>api('extensions/$extension/activate',body:{'challengeId':challenge,'conditionsVersion':conditions}))],
 if(auth.isNotEmpty)...[
 const Divider(),const Text('신청 승인 후 약정'),
 TextField(decoration:const InputDecoration(labelText:'신청 ID'),onChanged:(v)=>application=v.trim()),
 button('승인 조건과 약관',()async{final c=await api('applications/$application/conditions');final t=await api('terms');conditions=c['conditions_version'];if((t as List).isEmpty)throw Exception('활성 약관 없음');terms=t.first['terms_version'];return {'conditions':c,'terms':t};}),
 button('조건·약관 동의',()async=>await confirm('조회한 승인 조건과 약관을 읽고 동의합니까?')?api('applications/$application/consent',body:{'conditionsVersion':conditions,'termsVersion':terms,'agree':true}):data),
 button('인증번호 요청',()async{final r=await api('applications/$application/otp',body:{});challenge=r['challenge_id'];return r;}),
 input(otp,'로컬 인증번호'),
 button('인증번호 확인',()async{final r=await api('applications/$application/otp/verify',body:{'challengeId':challenge,'code':otp.text});otp.clear();return r;}),
 button('계약 활성화',()=>api('applications/$application/activate',body:{'challengeId':challenge,'conditionsVersion':conditions}))],
 if(tab=='분석')...[
 const Text('합성 학습 기반 교육용 분석입니다. 현재 연체·이력 부족의 점수 없음은 0% 또는 정상 판정이 아닙니다.'),
 button('분석 요청',()=>api('contracts/$contract/analyses',body:{'asOf':DateTime.now().toUtc().add(const Duration(hours:9)).toIso8601String().substring(0,10)},financial:true)),
 button('최신 리포트',()=>api('contracts/$contract/report')),button('분석 이력',()=>api('contracts/$contract/analyses'))]],
 if(busy)const LinearProgressIndicator(),if(error.isNotEmpty)Text(error,style:const TextStyle(color:Colors.red)),
 if(data!=null)Card(child:Padding(padding:const EdgeInsets.all(16),child:FinanceView(value:data,select:select))),
 const Text('응답의 미확정 금액(null)은 미확정입니다. 분석·거래 성공은 서버 상태와 결과로 확인하세요.')
 ]))),bottomNavigationBar:NavigationBar(selectedIndex:['홈','이자·계약','분석'].indexOf(tab),onDestinationSelected:(i)=>setState(()=>tab=['홈','이자·계약','분석'][i]),destinations:const [NavigationDestination(icon:Icon(Icons.account_balance_wallet_outlined),label:'홈'),NavigationDestination(icon:Icon(Icons.receipt_long),label:'이자·계약'),NavigationDestination(icon:Icon(Icons.bar_chart),label:'분석')]));
}
