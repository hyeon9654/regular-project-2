enum CreditStage { none, submitted, rejected, approved, agreed, active, overdue, matured, closed }
CreditStage creditStage(Map<String,dynamic>? contract,Map<String,dynamic>? application,DateTime today){
 if(contract!=null){if(contract['status']=='CLOSED')return CreditStage.closed;if(contract['status']=='ACTIVE'){
  final due=DateTime.tryParse('${contract['effective_maturity']??contract['maturity_date']??''}');
  if(due!=null&&!DateTime(today.year,today.month,today.day).isBefore(DateTime(due.year,due.month,due.day)))return CreditStage.matured;
  final episodes=contract['delinquency'];
  if(contract['delinquent']==true||(episodes is List&&episodes.any((e)=>e is Map&&e['resolved_at']==null))||(num.tryParse('${contract['overdue_unpaid']??0}')??0)>0)return CreditStage.overdue;
  return CreditStage.active;
 }}
 return switch(application?['status']){'SUBMITTED'=>CreditStage.submitted,'REJECTED'=>CreditStage.rejected,'APPROVED'=>CreditStage.approved,'AGREED'=>CreditStage.agreed,_=>CreditStage.none};
}
const stageLabels={CreditStage.none:'신청 전',CreditStage.submitted:'심사 중',CreditStage.rejected:'심사 완료',CreditStage.approved:'약정 대기',CreditStage.agreed:'인증 진행',CreditStage.active:'이용 중',CreditStage.overdue:'납부 확인 필요',CreditStage.matured:'만기 도래',CreditStage.closed:'계약 종료'};
