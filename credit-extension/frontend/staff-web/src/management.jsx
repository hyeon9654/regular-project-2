import React,{useState} from 'react';
export default function Management({tab,id,busy,get,post}){
 const [date,D]=useState(''),[base,B]=useState('0.03'),[spread,S]=useState('0.03'),[discount,F]=useState('0.01'),[reason,R]=useState(''),[invoice,I]=useState(''),[job,J]=useState('AUTO');
 const input=(label,value,set,type='text')=><label>{label}<input type={type} value={value} onChange={e=>set(e.target.value)}/></label>;
 return <>
 {tab==='계약 관리'&&<fieldset><legend>금리 관리 · 지연 청구 직원 검토</legend><p>이미 발생한 이자는 재계산하지 않습니다. 금리 적용 가능 날짜와 합계는 서버 정책으로 재검증됩니다.</p>
 {input('적용일 / 조정 납부기일',date,D,'date')}{input('기준금리 (비율)',base,B,'number')}{input('가산금리 (비율)',spread,S,'number')}{input('우대금리 (비율)',discount,F,'number')}{input('처리 사유',reason,R)}
 <button disabled={busy||!id||!date||!reason.trim()} onClick={()=>post(`staff/contracts/${id}/rates`,{effectiveDate:date,baseRate:Number(base),spreadRate:Number(spread),preferenceRate:Number(discount),reason})}>금리 변경 예약</button>
 {input('검토 대상 청구 ID',invoice,I)}<button disabled={busy||!invoice||!date||!reason.trim()} onClick={()=>post(`staff/invoices/${invoice}/review`,{revisedDue:date,reason})}>지연 청구 검토 확정</button>
 <p>금리 변경 이력은 위 계약 금융 상세의 current_rate 및 고객 금리 이력에서 확인합니다. 직원 전용 이력·청구 목록 API가 없는 항목은 전체 목록을 제공한다고 표시하지 않습니다.</p></fieldset>}
 {tab==='자동화 업무'&&<fieldset><legend>실패 업무 복구</legend><p>실패 상태와 사유를 먼저 확인하세요. 업무 기일·종류는 원 실패 작업과 일치해야 합니다.</p>
 {input('업무 기준일',date,D,'date')}<label>업무 유형<select value={job} onChange={e=>J(e.target.value)}>{['DAILY','RECOVER','AUTO','STATE'].map(v=><option key={v}>{v}</option>)}</select></label>
 <button disabled={busy||!id||!date} onClick={()=>post(`staff/contracts/${id}/jobs/requeue`,{businessDate:date,jobType:job})}>선택 계약 업무 재대기</button>
 <button disabled={busy} onClick={()=>post('staff/finance/jobs/run',{})}>허용된 스케줄러 처리 요청</button></fieldset>}
 {tab==='만기 연장'&&<p>목록에서 고객 동의 이전의 승인 조건·이력·상태를 확인하세요. 직원 승인만으로 만기일은 변경되지 않습니다.</p>}
 </>;
}
