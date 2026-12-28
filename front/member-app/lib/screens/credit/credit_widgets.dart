import 'dart:math' as math;
import '../../common/ui.dart';
import '../../common/colors.dart';
import '../../common/font.dart';
import '../../common/frame.dart';
import '../../common/icons.dart';
import '../../data/session.dart';

String creditWon(dynamic value) {
  if (value == null) return '미확정';
  final n = num.tryParse(value.toString());
  if (n == null) return '확인 필요';
  return '${n.truncate().toString().replaceAllMapped(RegExp(r'(\d)(?=(\d{3})+(?!\d))'), (m) => '${m[1]},')}원';
}
// 금융 분석 숫자에 단위를 붙인다 : 비율은 % , 횟수는 회 , 기간은 일 , 나머지는 금액이라 원
String creditFeature(String key, dynamic value) {
  final n = num.tryParse(value.toString());
  if (n == null || !n.isFinite) return '확인 필요';
  if (const ['utilization','mean_util30'].contains(key)) return '${(n * 100).toStringAsFixed(1)}%';
  if (const ['draw_count','repay_count','redraw_count'].contains(key)) return '${n.round()}회';
  if (const ['days_to_maturity','high_util_days'].contains(key)) return '${n.round()}일';
  return creditWon(n);
}
String creditDate(dynamic value) {
 if(value==null)return '미확정';
 final raw=value.toString();
 if(!raw.contains('T')||!RegExp(r'(Z|[+-]\d{2}:\d{2})$',caseSensitive:false).hasMatch(raw))return raw.split('T').first;
 final instant=DateTime.tryParse(raw);
 if(instant==null)return '확인 필요';
 return instant.toUtc().add(const Duration(hours:9)).toIso8601String().split('T').first;
}
String creditStatus(dynamic code) => const {'SUBMITTED':'심사 대기','APPROVED':'승인 조건 확인','REJECTED':'신청 반려','AGREED':'인증 및 약정 완료 대기','ACTIVATED':'계약 이용 중','AGREEMENT_PENDING':'약정 대기','ACTIVE':'이용 중','CLOSED':'계약 종료','REQUESTED':'처리 대기','APPLIED':'연장 완료','PREPARED':'계좌 인증 및 처리 대기','REMOTE_UNKNOWN':'은행 처리 결과 확인 중','REMOTE_CONFIRMED':'은행 처리 확인 · 금융 반영 중','CREDIT_COMMITTED':'금융 반영 완료 · 대사 중','RECONCILED':'거래 완료','REVIEW_REQUIRED':'직원 확인 필요','PENDING':'분석 대기','RUNNING':'분석 중','SUCCEEDED':'처리 완료','FAILED':'처리하지 못함','REVOKED':'철회됨'}[code] ?? '상태 확인 필요';

Widget creditTitle(String text) => Text(text,style:font(22,weight:700));
Widget creditNote(String text) => Text(text,style:font(13,color:AppColors.sub));
Widget creditLine(String label,String value) => Padding(padding:const EdgeInsets.symmetric(vertical:7),child:Row(crossAxisAlignment:CrossAxisAlignment.start,children:[Expanded(child:Text(label,style:font(14,color:AppColors.sub))),const SizedBox(width:12),Flexible(child:Text(value,textAlign:TextAlign.right,style:font(15,weight:600)))]));
Widget creditBox(List<Widget> children) => Container(padding:const EdgeInsets.all(20),decoration:BoxDecoration(color:Colors.white,border:Border.all(color:AppColors.line2),borderRadius:BorderRadius.circular(18)),child:Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:children));
Widget creditChevron()=>Transform.rotate(angle:math.pi,child:const AppIcon('back'));
Widget creditResultIcon(bool done)=>Center(child:SizedBox(width:56,height:56,child:done?CustomPaint(painter:_ResultPainter()):const AppIcon('refresh',size:56,color:AppColors.pink)));
class _ResultPainter extends CustomPainter {
 @override void paint(Canvas c,Size s){final p=Paint()..color=AppColors.pink..style=PaintingStyle.stroke..strokeWidth=3..strokeCap=StrokeCap.round;c.drawCircle(Offset(s.width/2,s.height/2),s.width/2-3,p);c.drawPath(Path()..moveTo(15,28)..lineTo(24,37)..lineTo(41,19),p);}
 @override bool shouldRepaint(covariant CustomPainter oldDelegate)=>false;
}
Widget creditHeader(BuildContext context,String title) => SizedBox(height:60,child:Row(children:[IconButton(onPressed:()=>Navigator.maybePop(context),icon:const AppIcon('back'),tooltip:'뒤로'),Expanded(child:Text(title,style:font(18,weight:600))),Padding(padding:const EdgeInsets.only(right:20),child:Image.asset('assets/images/fink-logo.png',height:21))]));
Widget creditPage(BuildContext context,String title,List<Widget> children,{Widget? footer}) => _CreditSessionGuard(child:AppScreen(header:creditHeader(context,title),body:AppBody(padding:const EdgeInsets.fromLTRB(20,16,20,28),gap:18,children:children),footer:footer));
class _CreditSessionGuard extends StatefulWidget {
 final Widget child;const _CreditSessionGuard({required this.child});
 @override State<_CreditSessionGuard> createState()=>_CreditSessionGuardState();
}
class _CreditSessionGuardState extends State<_CreditSessionGuard> {
 late final int epoch=Session.authEpoch;
 @override void initState(){super.initState();Session.authenticationChanges.addListener(changed);}
 void changed(){if(mounted)setState((){});}
 @override void dispose(){Session.authenticationChanges.removeListener(changed);super.dispose();}
 @override Widget build(BuildContext context)=>epoch==Session.authEpoch&&Session.customerId!=null?widget.child:AppScreen(header:creditHeader(context,'로그인 확인'),body:AppBody(children:[creditTitle('로그인 상태가 변경됐습니다.'),creditNote('이전 회원의 금융 정보는 표시하지 않습니다. 홈에서 다시 진입해 주세요.')]));
}

/// A real canvas illustration: perspective card, layered metallic coin and embossed lettering.
class CreditIllustration extends StatelessWidget {
  const CreditIllustration({super.key});
  @override Widget build(BuildContext context)=>Semantics(label:'Fink 마이너스통장 카드와 원화 동전',image:true,child:SizedBox(height:245,child:CustomPaint(painter:_CardPainter(),size:const Size(double.infinity,245))));
}
class _CardPainter extends CustomPainter {
  void text(Canvas c,String s,Offset at,double size,Color color,{FontWeight weight=FontWeight.w700}){final p=TextPainter(text:TextSpan(text:s,style:TextStyle(fontSize:size,color:color,fontWeight:weight)),textDirection:TextDirection.ltr);p.layout();p.paint(c,at);}
  @override void paint(Canvas canvas,Size size){
    final scale=math.min(size.width/360,1.0);canvas.save();canvas.translate((size.width-360*scale)/2,8);canvas.scale(scale);
    canvas.drawOval(const Rect.fromLTWH(42,204,276,22),Paint()..color=AppColors.pink.withValues(alpha:.09)..maskFilter=const MaskFilter.blur(BlurStyle.normal,10));
    canvas.save();canvas.translate(25,57);canvas.rotate(-.13);
    final r=RRect.fromRectAndRadius(const Rect.fromLTWH(0,0,294,167),const Radius.circular(19));
    canvas.drawShadow(Path()..addRRect(r),AppColors.pink.withValues(alpha:.35),14,false);
    canvas.drawRRect(r,Paint()..shader=const LinearGradient(begin:Alignment.topLeft,end:Alignment.bottomRight,colors:[Color(0xFFFF82B8),Color(0xFFD6006F),Color(0xFF9A0054)]).createShader(r.outerRect));
    canvas.drawRRect(r.deflate(1),Paint()..style=PaintingStyle.stroke..color=Colors.white.withValues(alpha:.35));
    text(canvas,'Fink!',const Offset(24,19),30,Colors.white);text(canvas,'CREDIT LINE',const Offset(25,61),12,Colors.white.withValues(alpha:.9));
    canvas.drawRRect(RRect.fromRectAndRadius(const Rect.fromLTWH(26,99,35,27),const Radius.circular(5)),Paint()..color=const Color(0xFFECD6A3));
    canvas.drawLine(const Offset(26,111),const Offset(61,111),Paint()..color=const Color(0xFFB99D68));
    canvas.drawLine(const Offset(44,99),const Offset(44,126),Paint()..color=const Color(0xFFB99D68));
    text(canvas,'YOUR EVERYDAY POSSIBILITY',const Offset(25,141),8,Colors.white.withValues(alpha:.8));canvas.restore();
    const center=Offset(283,168);canvas.drawOval(const Rect.fromLTWH(233,122,104,106),Paint()..color=const Color(0xFFC18517));
    canvas.drawCircle(center,49,Paint()..shader=const LinearGradient(begin:Alignment.topLeft,end:Alignment.bottomRight,colors:[Color(0xFFFFF2B2),Color(0xFFF5C850),Color(0xFFD79720)]).createShader(Rect.fromCircle(center:center,radius:49)));
    canvas.drawCircle(center,41,Paint()..style=PaintingStyle.stroke..strokeWidth=2..color=const Color(0xFFB78321));
    for(int i=0;i<40;i++){final a=i*math.pi/20;canvas.drawLine(center+Offset(math.cos(a)*44,math.sin(a)*44),center+Offset(math.cos(a)*47,math.sin(a)*47),Paint()..strokeWidth=1..color=const Color(0xFFCB9A36));}
    text(canvas,'₩',const Offset(261,140),43,const Color(0xFFAA7418));canvas.restore();
  }
  @override bool shouldRepaint(covariant CustomPainter oldDelegate)=>false;
}

class CreditTrend extends StatelessWidget {
  final List<num> values;
  const CreditTrend(this.values,{super.key});
  @override Widget build(BuildContext context)=>values.length<2 ? creditNote('추이를 표시할 관측 이력이 부족합니다.') : SizedBox(height:130,child:CustomPaint(painter:_TrendPainter(values),size:const Size(double.infinity,130)));
}
class _TrendPainter extends CustomPainter {
 final List<num> values;_TrendPainter(this.values);
 @override void paint(Canvas c,Size s){final maxValue=values.reduce((a,b)=>a>b?a:b).toDouble();final minValue=values.reduce((a,b)=>a<b?a:b).toDouble();final range=math.max(1.0,maxValue-minValue);final path=Path();for(int i=0;i<values.length;i++){final x=8+(s.width-16)*i/(values.length-1);final y=s.height-12-(s.height-24)*(values[i]-minValue)/range;if(i==0){path.moveTo(x,y);}else{path.lineTo(x,y);}}c.drawPath(path,Paint()..color=AppColors.pink..style=PaintingStyle.stroke..strokeWidth=3..strokeJoin=StrokeJoin.round);}
 @override bool shouldRepaint(covariant _TrendPainter old)=>old.values!=values;
}
