import 'package:material_ui/material_ui.dart';

const fieldNames={'agreed_limit':'약정 한도','used_principal':'사용 원금','available_limit':'가용 한도','current_rate':'적용 금리','annual_rate':'연이율 (비율)','effective_maturity':'만기일','payment_day':'이자 납부일','normal_unpaid':'미납 일반이자','overdue_unpaid':'미납 연체이자','principal_paid':'원금 충당액','normal_paid':'일반이자 충당액','overdue_paid':'연체이자 충당액','principal_after':'거래 후 원금','available_after':'거래 후 가용 한도','status':'처리 상태','score':'교육용 모델 점수','band':'위험 구간','data_sufficiency':'데이터 충분성','model_version':'모델 버전','as_of':'분석 기준일','risk_factors':'개인 모델 기여도','guidance':'관측 기반 안내','next_scheduled_amount':'다음 청구 예상액','next_scheduled_payment_date':'다음 납부일','conditions_version':'승인 조건 버전','approved_limit':'승인 한도','approved_rate':'승인 금리','reason':'처리 사유','due_date':'납부기일','created_at':'생성 시각','contribution':'모델 log-odds 기여도','direction':'기여 방향','feature':'특징','binding':'확정 충당 여부'};
String display(Object? v)=>v==null?'미확정 / 정보 없음':v is num?v.toString():v.toString();
class FinanceView extends StatelessWidget{
 final dynamic value;final void Function(Map<String,dynamic>) select;
 const FinanceView({super.key,required this.value,required this.select});
 @override Widget build(BuildContext context){
  if(value==null)return const Text('조회된 정보가 없습니다.');
  if(value is List){final rows=value as List;if(rows.isEmpty)return const Text('내역이 없습니다.');return Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[
   if(rows.length>1&&rows.every((r)=>r is Map&&r['principal'] is num))...[
    const Text('관측 기간 사용 원금 추이'),SizedBox(height:140,child:CustomPaint(painter:PrincipalChart(rows.map((r)=>(r['principal'] as num).toDouble()).toList()))),const Text('가로: 일별 관측 순서 · 세로: 사용 원금 (원)')],
   for(final r in rows)Card(elevation:0,shape:RoundedRectangleBorder(side:const BorderSide(color:Color(0xFFE5E7EB)),borderRadius:BorderRadius.circular(12)),child:Padding(padding:const EdgeInsets.all(16),child:Column(children:[if(r is Map && (r.containsKey('contract_id')||r.containsKey('application_id')||r.containsKey('extension_id')))TextButton(onPressed:()=>select(Map<String,dynamic>.from(r)),child:const Text('이 내역 선택')),FinanceView(value:r,select:select)])))
  ]);}
  if(value is Map){final m=value as Map;return Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[
   if(m['agreed_limit'] is num && m['used_principal'] is num)...[
    const Text('Fink! 마이너스통장',style:TextStyle(fontWeight:FontWeight.bold,fontSize:20)),
    Text('사용 원금 ${m['used_principal']}원',style:const TextStyle(fontSize:26,fontWeight:FontWeight.w700)),
    LinearProgressIndicator(value:((m['used_principal'] as num)/(m['agreed_limit'] as num)).clamp(0,1).toDouble(),color:const Color(0xFFD6006F),backgroundColor:const Color(0xFFFFEAF3)),
    Text('한도 소진율 ${((m['used_principal'] as num)/(m['agreed_limit'] as num)*100).toStringAsFixed(1)}%')],
   for(final e in m.entries)Padding(padding:const EdgeInsets.symmetric(vertical:6),child:e.value is Map||e.value is List?ExpansionTile(title:Text(fieldNames[e.key]??e.key.toString()),initiallyExpanded:['summary','latest_success','risk_factors','debts'].contains(e.key),children:[FinanceView(value:e.value,select:select)]):Row(crossAxisAlignment:CrossAxisAlignment.start,children:[Expanded(child:Text(fieldNames[e.key]??e.key.toString(),style:const TextStyle(color:Color(0xFF4B5563)))),Expanded(child:SelectableText(display(e.value)))]))
  ]);}
  return SelectableText(display(value));
 }
}
class PrincipalChart extends CustomPainter{
 final List<double> values;PrincipalChart(this.values);
 @override void paint(Canvas canvas,Size size){if(values.length<2)return;final high=values.reduce((a,b)=>a>b?a:b);final p=Path();for(var i=0;i<values.length;i++){final x=i/(values.length-1)*size.width,y=size.height-(high==0?0:values[i]/high*(size.height-10));if(i==0){p.moveTo(x,y);}else{p.lineTo(x,y);}}canvas.drawPath(p,Paint()..color=const Color(0xFFD6006F)..strokeWidth=2..style=PaintingStyle.stroke);}
 @override bool shouldRepaint(PrincipalChart old)=>true;
}
