import 'dart:convert';
import '../../common/ui.dart';
import '../../common/buttons.dart';
import '../../common/font.dart';
import '../../common/colors.dart';
import '../../api/client.dart';
import '../../api/credit_api.dart';
import '../../data/session.dart';
import 'credit_widgets.dart';

const _labels={'normal_due':'청구 일반이자','overdue_due':'청구 연체이자','normal_unpaid':'미납 일반이자','overdue_unpaid':'미납 연체이자','normal_paid':'일반이자 납부','overdue_paid':'연체이자 납부','principal_paid':'원금 상환','borrowed':'추가 이용 원금','principal_after':'거래 후 원금','amount':'거래 금액','requested':'요청 금액','used_principal':'이용 원금','agreed_limit':'약정 한도','closing_principal':'일 마감 원금','ceiling':'회당 출금 상한'};
Widget creditRecord(CreditRow row)=>creditBox([
 if(row['business_date']!=null||row['due_date']!=null||row['created_at']!=null||row['booked_at']!=null)creditNote(creditDate(row['business_date']??row['due_date']??row['booked_at']??row['created_at'])),
 if(row['kind']!=null)Text(const {'DRAW':'인출','GENERAL_REPAY':'일반 상환','AUTO_INTEREST':'자동 이자 납부'}[row['kind']]??'금융 내역',style:font(16,weight:600)),
 if(row['state']!=null||row['status']!=null)creditLine('처리 상태',creditStatus(row['state']??row['status'])),
 for(final entry in _labels.entries)if(row.containsKey(entry.key)&&row[entry.key]!=null)entry.key=='amount'&&row['business_date']!=null?creditLine('계산 이자','${row[entry.key]}원'):creditLine(entry.value,creditWon(row[entry.key])),
 if(row['annual_rate']!=null)creditLine('적용 연이율','${(num.parse('${row['annual_rate']}')*100).toStringAsFixed(2)}%'),
 if(row['effective_date']!=null)creditLine('금리 적용일',creditDate(row['effective_date'])),
 if(row['maturity_date']!=null)creditLine('만기일',creditDate(row['maturity_date'])),
 if(row['reason']!=null)creditNote(row['reason'].toString().replaceAll(RegExp(r'[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}'),'관련 계약')),
]);

class CreditDataScreen extends StatefulWidget {
 final CreditApi api;final String title,path;final List<String> otherPaths;
 const CreditDataScreen({super.key,required this.api,required this.title,required this.path,this.otherPaths=const []});
 @override State<CreditDataScreen> createState()=>_DataState();
}
class _DataState extends State<CreditDataScreen>{
 List<List<CreditRow>> groups=[];bool busy=true;String error='';late final int epoch=Session.authEpoch;
 @override void initState(){super.initState();load();}
 Future<void> load()async{setState(()=>busy=true);try{final values=await Future.wait([widget.path,...widget.otherPaths].map(widget.api.list));if(mounted&&epoch==Session.authEpoch)setState(()=>groups=values);}on ApiError catch(e){if(mounted&&epoch==Session.authEpoch)setState(()=>error=e.message);}finally{if(mounted&&epoch==Session.authEpoch)setState(()=>busy=false);}}
 @override Widget build(BuildContext context)=>creditPage(context,widget.title,[if(busy)const Center(child:CircularProgressIndicator()),if(error.isNotEmpty)Text(error),for(int i=0;i<groups.length;i++)...[creditTitle(_pathTitle([widget.path,...widget.otherPaths][i])),if(groups[i].isEmpty)creditNote('조회할 내역이 없습니다.'),for(final row in groups[i])creditRecord(row)],AppButton('새로고침',onTap:busy?null:load,kind:'line')]);
 String _pathTitle(String p){final part=p.split('/').last;return const {'invoices':'확정 청구와 미납','daily-interest':'일별 계산 이자','payments':'납부와 충당','transactions':'이용 내역','rates':'금리 변경 이력','reviews':'심사 이력','contracts':'계약 이력'}[part]??'조회 내역';}
}

class CreditMandateScreen extends StatefulWidget{
 final CreditApi api;final CreditRow contract;
 const CreditMandateScreen({super.key,required this.api,required this.contract});
 @override State<CreditMandateScreen> createState()=>_MandateState();
}
class _MandateState extends State<CreditMandateScreen>{
 final ceiling=TextEditingController();List<CreditRow> mandates=[];bool borrow=false,busy=false;String error='';late final int epoch=Session.authEpoch;
 String get path=>'/contracts/${widget.contract['contract_id']}';
 @override void initState(){super.initState();run(load);}
 @override void dispose(){ceiling.dispose();super.dispose();}
 Future<void> load()async{final rows=await widget.api.list('$path/mandates');final consent=await widget.api.object('$path/interest-credit-consent');if(mounted&&epoch==Session.authEpoch)setState((){mandates=rows;borrow=consent['enabled']==true;});}
 Future<void> run(Future<void> Function() f)async{if(busy||epoch!=Session.authEpoch)return;setState((){busy=true;error='';});try{await f();}on ApiError catch(e){if(mounted&&epoch==Session.authEpoch)setState(()=>error=e.message);}finally{if(mounted&&epoch==Session.authEpoch)setState(()=>busy=false);}}
 Future<String?> password()async{final controller=TextEditingController();try{return await showDialog<String>(context:context,builder:(c)=>AlertDialog(title:const Text('이자 출금 약정 계좌 인증'),content:TextField(controller:controller,obscureText:true,enableSuggestions:false,autocorrect:false,maxLength:4,keyboardType:TextInputType.number,decoration:const InputDecoration(labelText:'계좌 비밀번호 4자리')),actions:[TextButton(onPressed:()=>Navigator.pop(c),child:const Text('취소')),TextButton(onPressed:()=>Navigator.pop(c,controller.text),child:const Text('약정에 동의하고 인증'))]));}finally{controller.clear();controller.dispose();}}
 Future<void> register([CreditRow? old])async{
  final cap=old==null?int.tryParse(ceiling.text):num.tryParse('${old['ceiling']}')?.toInt();if(cap==null||cap<=0){setState(()=>error='동의할 회당 출금 상한을 원 단위로 입력해 주세요.');return;}
  final pin=await password();if(pin==null||!mounted)return;if(!RegExp(r'^\d{4}$').hasMatch(pin)){setState(()=>error='계좌 비밀번호는 네 자리입니다.');return;}
  await run(()async{await widget.api.post('$path/mandates',{'mandateId':old?['mandate_id']??Session.makeUuid(),'ceiling':cap,'password':pin});await load();});
 }
 Future<void> changeBorrow(bool value)async{final accepted=await showDialog<bool>(context:context,builder:(c)=>AlertDialog(title:Text(value?'이자용 추가 차입 동의':'추가 차입 동의 철회'),content:Text(value?'잔액 부족 시 가용 한도 내에서 별도 대출 인출로 이자를 납부하는 데 동의합니다. 원금과 향후 이자 부담이 증가할 수 있으며 이용 제한 시 차입되지 않습니다.':'새로운 이자용 추가 차입을 허용하지 않습니다. 이자 출금 약정 자체는 별도로 관리됩니다.'),actions:[TextButton(onPressed:()=>Navigator.pop(c,false),child:const Text('취소')),TextButton(onPressed:()=>Navigator.pop(c,true),child:const Text('확인'))]));if(accepted==true)await run(()async{await widget.api.post('$path/interest-credit-consent',{'agree':value});await load();});}
 @override Widget build(BuildContext context)=>creditPage(context,'자동 이자 납부',[
  creditTitle('출금 약정과 추가 차입은\n각각 동의합니다.'),creditNote('출금 약정은 이 계약의 확정 이자 납부에만 사용합니다. 약정 기간은 계약 기간 이내이며 만기·철회·동결·인증수단 변경 등 제한을 우회하지 않습니다.'),
  TextField(controller:ceiling,keyboardType:TextInputType.number,decoration:const InputDecoration(labelText:'회당 자동 출금 상한 (원)')),
  AppButton('출금 약정 및 계좌 인증',onTap:busy?null:register),
  for(final row in mandates)...[creditRecord(row),creditLine('약정 종료',creditDate(row['ends_at'])),if(row['state']=='PENDING')TextButton(onPressed:busy?null:()=>register(row),child:const Text('이전 약정 등록 확인')),if(row['state']!='REVOKED')TextButton(onPressed:busy?null:()=>run(()async{await widget.api.post('$path/mandates/${row['mandate_id']}/revoke');await load();}),child:const Text('이 출금 약정 철회'))],
  SwitchListTile(contentPadding:EdgeInsets.zero,title:const Text('잔액 부족 시 이자용 추가 차입'),subtitle:const Text('출금 약정과 별도의 선택 동의입니다.'),value:borrow,onChanged:busy?null:changeBorrow),
  if(error.isNotEmpty)Text(error,style:font(14,color:AppColors.orange)),if(busy)const Center(child:CircularProgressIndicator()),AppButton('다시 조회',kind:'line',onTap:busy?null:()=>run(load)),
 ]);
}

class CreditLifecycleScreen extends StatefulWidget{
 final CreditApi api;final CreditRow contract;
 const CreditLifecycleScreen({super.key,required this.api,required this.contract});
 @override State<CreditLifecycleScreen> createState()=>_LifecycleState();
}
class _LifecycleState extends State<CreditLifecycleScreen>{
 List<CreditRow> extensions=[];bool busy=false,agree=false,verified=false;String error='',notice='',challenge='',active='';final code=TextEditingController();late final int epoch=Session.authEpoch;
 String get path=>'/contracts/${widget.contract['contract_id']}';
 @override void initState(){super.initState();run(load);}
 @override void dispose(){code.clear();code.dispose();super.dispose();}
 Future<void> load()async{final rows=await widget.api.list('$path/extensions');if(mounted&&epoch==Session.authEpoch)setState(()=>extensions=rows);}
 Future<void> run(Future<void> Function() f)async{if(busy||epoch!=Session.authEpoch)return;setState((){busy=true;error='';});try{await f();}on ApiError catch(e){if(mounted&&epoch==Session.authEpoch)setState(()=>error=e.message);}finally{if(mounted&&epoch==Session.authEpoch)setState(()=>busy=false);}}
 Future<void> close()async{final yes=await showDialog<bool>(context:context,builder:(c)=>AlertDialog(title:const Text('최종 정산 후 계약 종료'),content:const Text('원금·일반이자·연체이자와 진행 중 금융 의무가 모두 정산돼야 종료됩니다. 종료일 이자 확정 전에는 정산 대기 상태가 됩니다.'),actions:[TextButton(onPressed:()=>Navigator.pop(c,false),child:const Text('취소')),TextButton(onPressed:()=>Navigator.pop(c,true),child:const Text('종료 요청'))]));if(yes==true)await run(()async{final r=await widget.api.send('$path/closure');notice=creditStatus(r['status']);});}
 @override Widget build(BuildContext context)=>creditPage(context,'연장 및 계약 종료',[
  creditLine('현재 만기',creditDate(widget.contract['effective_maturity']??widget.contract['maturity_date'])),creditNote('연장은 직원 심사와 고객 약정·인증이 필요하며 자동 승인되지 않습니다. 연장 완료 후 자동 출금 약정은 새 기간으로 다시 동의해야 합니다.'),
  AppButton('만기 연장 신청',onTap:busy?null:()=>run(()async{await widget.api.post('$path/extensions');await load();})),
  for(final e in extensions)...[
   creditRecord(e),creditLine('연장 후 만기',creditDate(e['new_maturity'])),
   if(['APPROVED','AGREED'].contains(e['status']))...[
    CheckboxListTile(value:agree&&active==e['extension_id'],onChanged:busy?null:(v)=>setState((){active=e['extension_id'];agree=v??false;verified=false;challenge='';}),title:const Text('승인된 금리와 연장 기간에 동의합니다.'),contentPadding:EdgeInsets.zero),
    AppButton('연장 약정 동의',onTap:busy||!agree||active!=e['extension_id']?null:()=>run(()async{await widget.api.post('/extensions/${e['extension_id']}/consents',{'conditionsVersion':e['conditions_version'],'agree':true});await load();})),
    if(e['status']=='AGREED')AppButton('연장 SMS 인증 요청',kind:'line',onTap:busy?null:()=>run(()async{final r=await widget.api.send('/extensions/${e['extension_id']}/otp/challenges');active=e['extension_id'];challenge=r['challengeId'].toString();verified=false;})),
    if(challenge.isNotEmpty&&active==e['extension_id'])...[
     TextField(controller:code,maxLength:6,keyboardType:TextInputType.number,decoration:const InputDecoration(labelText:'문자 인증번호 6자리')),
     AppButton('연장 인증 확인',onTap:busy?null:()=>run(()async{await widget.api.post('/extensions/${e['extension_id']}/otp/verify',{'challengeId':challenge,'code':code.text});verified=true;code.clear();})),
     if(verified)AppButton('인증한 조건으로 연장',onTap:busy?null:()=>run(()async{await widget.api.post('/extensions/${e['extension_id']}/apply',{'conditionsVersion':e['conditions_version'],'challengeId':challenge});verified=false;challenge='';notice='연장됐습니다. 자동 출금 약정은 다시 등록해 주세요.';await load();})),
    ],
   ],
  ],
  const Divider(),creditTitle('계약 종료'),creditNote('원금이 0원이 되어도 계약은 자동 종료되지 않습니다.'),AppButton('최종 정산 및 종료 요청',kind:'line',onTap:busy?null:close),if(notice.isNotEmpty)Text(notice),if(error.isNotEmpty)Text(error,style:font(14,color:AppColors.orange)),if(busy)const Center(child:CircularProgressIndicator()),TextButton(onPressed:busy?null:()=>run(load),child:const Text('진행 상태 새로고침')),
 ]);
}

CreditRow? creditAnalysisResult(dynamic value){try{if(value is String)return creditMap(jsonDecode(value));if(value is Map&&value['value'] is String)return creditMap(jsonDecode(value['value']));if(value is Map)return creditMap(value);}catch(_){}return null;}
class CreditAnalysisScreen extends StatefulWidget{
 final CreditApi api;final CreditRow contract;
 const CreditAnalysisScreen({super.key,required this.api,required this.contract});
 @override State<CreditAnalysisScreen> createState()=>_AnalysisState();
}
class _AnalysisState extends State<CreditAnalysisScreen>{
 List<CreditRow> jobs=[];CreditRow? selected;bool busy=false;String error='';late final int epoch=Session.authEpoch;
 String get path=>'/contracts/${widget.contract['contract_id']}';
 @override void initState(){super.initState();run(load);}
 Future<void> load()async{final rows=await widget.api.list('$path/analyses');if(mounted&&epoch==Session.authEpoch)setState((){jobs=rows;if(selected==null&&rows.isNotEmpty)selected=rows.first;});}
 Future<void> run(Future<void> Function() f)async{if(busy||epoch!=Session.authEpoch)return;setState((){busy=true;error='';});try{await f();}on ApiError catch(e){if(mounted&&epoch==Session.authEpoch)setState(()=>error=e.message);}finally{if(mounted&&epoch==Session.authEpoch)setState(()=>busy=false);}}
 @override Widget build(BuildContext context){final result=creditAnalysisResult(selected?['result']);final summary=result?['summary'] is Map?creditMap(result!['summary']):<String,dynamic>{};final report=result?['report'] is Map?creditMap(result!['report']):<String,dynamic>{};final daily=report['daily'] is List?creditRows(report['daily']):<CreditRow>[];final factors=result?['risk_factors'] is List?creditRows(result!['risk_factors']):<CreditRow>[];final score=result?['score'];
  const featureNames={'utilization':'현재 한도 소진율','mean_util30':'최근 한도 소진율','principal_trend':'원금 변화','draw_count':'인출 횟수','repay_count':'상환 횟수','unpaid_interest':'미납 이자','days_to_maturity':'만기 잔여 기간','high_util_days':'높은 한도 사용 지속','redraw_count':'반복 인출','cash_in':'확인 가능한 유입','cash_out':'확인 가능한 유출','principal':'이용 원금','interest_paid':'이자 납부','interest_charged':'청구 이자'};
  return creditPage(context,'나의 금융 분석',[
   creditTitle('나의 이용 흐름을\n살펴보세요.'),creditNote('합성 데이터로 학습한 교육용 분석이며 실제 신용평가나 검증된 연체 확률이 아닙니다. 대출 승인·금리·한도를 자동 변경하지 않습니다.'),
   AppButton('오늘 기준 분석 요청',onTap:busy?null:()=>run(()async{final now=DateTime.now().toUtc().add(const Duration(hours:9));selected=await widget.api.send('$path/analyses',{'asOf':now.toIso8601String().split('T').first,'requestKey':creditKey()});await load();})),
   if(selected!=null)...[
    creditLine('처리 상태',creditStatus(selected!['status'])),
    if(['PENDING','RUNNING'].contains(selected!['status']))creditNote('아직 분석 중입니다. 결과 조회로 상태를 확인해 주세요.'),
    if(selected!['status']=='FAILED')creditNote('분석하지 못했습니다. 모델 연결 또는 데이터 상태를 확인한 후 다시 요청해 주세요. 기존 금융 거래에는 영향을 주지 않습니다.'),
    TextButton(onPressed:busy?null:()=>run(()async{selected=await widget.api.object('/analyses/${selected!['job_id']}');await load();}),child:const Text('선택한 분석 결과 조회')),
   ],
   if(result!=null)...[
    creditBox([Text(result['band']=='CURRENT_OVERDUE'?'현재 연체 상태':result['band']=='INSUFFICIENT'||score==null?'금융 이력이 부족합니다':const {'LOW':'낮음','MEDIUM':'보통','HIGH':'높음'}[result['band']]??'분석 상태 확인',style:font(24,weight:700)),if(result['band']=='INSUFFICIENT'||score==null)creditNote('최소 60일의 관측 이력 등 데이터 조건이 충족되지 않아 위험 점수를 제공하지 않습니다.'),if(score!=null)creditLine('향후 30일 교육용 위험 점수','${(num.parse('$score')*100).toStringAsFixed(1)}%'),creditLine('분석 기준일',creditDate(result['as_of'])),creditLine('관측 기간','${result['observed_days']??0}일'),creditLine('모델 버전','${result['model_version']??'확인 필요'}')]),
    creditTitle('이용 원금 추이'),CreditTrend(daily.map((r)=>num.tryParse('${r['principal']}')).whereType<num>().toList()),
    if(result['features'] is Map)creditBox([for(final entry in featureNames.entries)if((result['features'] as Map)[entry.key]!=null)creditLine(entry.value,creditFeature(entry.key,(result['features'] as Map)[entry.key]))]),
    creditTitle('금융 관리 참고'),if(summary['guidance'] is List)for(final g in creditRows(summary['guidance']))creditNote('${g['message']}'),
    if(factors.isNotEmpty)...[creditTitle('모델의 주요 기여 요인'),creditNote('개별 모델 점수에 대한 기여이며 인과관계 또는 SHAP 결과가 아닙니다.'),for(final f in factors)creditLine(featureNames[f['feature']]??'금융 이용 특징',f['direction']=='INCREASES_MODEL_SCORE'?'점수 증가 방향':'점수 감소 방향')],
    creditNote('확인할 수 없는 외부 현금흐름은 결측값으로 처리합니다. 소비 카테고리나 소득을 추정해 표시하지 않습니다.'),
   ],
   if(jobs.isEmpty&&!busy)creditNote('저장된 분석 이력이 없습니다.'),
   for(final job in jobs)ListTile(contentPadding:EdgeInsets.zero,title:Text(creditDate(job['as_of'])),subtitle:Text(creditStatus(job['status'])),trailing:creditChevron(),onTap:busy?null:()=>run(()async{selected=await widget.api.object('/analyses/${job['job_id']}');})),
   if(error.isNotEmpty)Text(error,style:font(14,color:AppColors.orange)),if(busy)const Center(child:CircularProgressIndicator()),
  ]);
 }
}
