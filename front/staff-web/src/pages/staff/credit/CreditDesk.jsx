import { useEffect, useRef, useState } from 'react';
import { creditRead, creditWrite, creditState, creditMoney } from '../../../api/creditApi';
import { errorText } from '../../../api/client';
import './credit.css';

// 서버는 한국 날짜를 UTC 시각(전날 15시)으로 보낸다. 고객 앱처럼 한국 시간으로 바꾼 뒤 날짜만 쓴다.
const date = (v) => {
  if (!v) return '미확정';
  const raw = String(v);
  if (!/T.*(Z|[+-]\d{2}:\d{2})$/i.test(raw)) return raw.split('T')[0];
  const time = new Date(raw).getTime();
  return Number.isNaN(time) ? '확인 필요' : new Date(time + 9 * 60 * 60 * 1000).toISOString().split('T')[0];
};
// 로그인이 풀리면( 401 ) 서버가 아무것도 저장하지 않으므로 그 사실과 할 일을 함께 알린다
const failText = (e) => e.response?.status === 401 ? '로그인 시간이 지나 요청이 처리되지 않았습니다. 로그아웃한 뒤 다시 로그인해 주세요.' : errorText(e);
const rate = (v) => v == null ? '미확정' : `${(Number(v) * 100).toFixed(2)}%`;
export default function CreditDesk({ user }) {
  const [applications, setApplications] = useState([]), [contracts, setContracts] = useState([]);
  const [tab, setTab] = useState('applications'), [filter, setFilter] = useState('');
  const [selected, setSelected] = useState(null), [detail, setDetail] = useState(null), [sections, setSections] = useState({});
  const [busy, setBusy] = useState(false), [error, setError] = useState(''), [notice, setNotice] = useState('');
  const [approver, setApprover] = useState(false), [limit, setLimit] = useState(''), [annualRate, setAnnualRate] = useState(''), [reason, setReason] = useState('');
  const generation = useRef(0);
  useEffect(() => { let live = true; const ticket = ++generation.current;
    setApplications([]); setContracts([]); setDetail(null); setSelected(null); setSections({}); setApprover(false); setBusy(true); setError('');
    Promise.all([creditRead('/applications'), creditRead('/contracts'), creditWrite('/identity')]).then(([a,c,identity]) => {
      if (!live || generation.current !== ticket) return;
      setApplications(a); setContracts(c); setApprover(identity.authorities?.includes('CREDIT_APPROVER') === true);
    }).catch(e => { if (live && generation.current === ticket) setError(failText(e)); }).finally(() => { if (live && generation.current === ticket) setBusy(false); });
    return () => { live = false; generation.current++; };
  }, [user]);
  async function action(work) { if (busy) return; const ticket = ++generation.current; setBusy(true); setError(''); setNotice('');
    try { await work(ticket); } catch(e) { if (ticket === generation.current) setError(failText(e)); }
    finally { if (ticket === generation.current) setBusy(false); }
  }
  async function refresh(ticket) {
    const [a,c] = await Promise.all([creditRead('/applications'),creditRead('/contracts')]);
    if (ticket !== generation.current) return; setApplications(a); setContracts(c);
  }
  async function show(row, mode = tab) { await action(async ticket => {
    const id = mode === 'applications' ? row.application_id : row.contract_id;
    const d = await creditRead(`/${mode}/${id}`);
    const names = mode === 'applications' ? ['reviews'] : ['invoices','payments','transactions','rates','extensions'];
    const values = await Promise.all(names.map(n => creditRead(`/${mode}/${id}/${n}`)));
    if (ticket !== generation.current) return;
    setSelected(row); setDetail(d); setSections(Object.fromEntries(names.map((n,i)=>[n,values[i]])));
    setLimit(d.recommended_limit == null ? '' : String(d.recommended_limit));
    setAnnualRate(d.recommended_rate == null ? '' : String(Number(d.recommended_rate)*100)); setReason('');
  }); }
  async function decide(approve) { if (!reason.trim()) {setError('심사 사유를 입력해 주세요.');return;}
    const amount = Number(limit), r = Number(annualRate);
    if (approve && (!limit || !annualRate || !Number.isInteger(amount) || amount<500000 || amount>30000000 || amount%100000 || !Number.isFinite(r) || r<0 || r>12)) {setError('승인 한도와 연이율 범위를 확인해 주세요.');return;}
    if (!window.confirm(approve ? '입력한 조건으로 승인하시겠습니까? 고객 약정 전에는 활성화되지 않습니다.' : '신청을 반려하시겠습니까?')) return;
    await action(async ticket => { const d=await creditWrite(`/applications/${detail.application_id}/decision`,{approve,approvedLimit:approve?amount:null,approvedRate:approve?r/100:null,reason:reason.trim()});
      if(ticket!==generation.current)return;setDetail(d);setNotice('심사 결과를 저장했습니다.');await refresh(ticket);
    });
  }
  async function extension(e,approve) { if(!reason.trim() || approve && (!annualRate || Number(annualRate)<0 || Number(annualRate)>12)){setError('연장 금리와 사유를 확인해 주세요.');return;}
    if(!window.confirm(approve?'연장 조건을 승인하시겠습니까? 고객 동의·인증 전 만기는 변경되지 않습니다.':'연장을 반려하시겠습니까?'))return;
    await action(async ticket=>{await creditWrite(`/extensions/${e.extension_id}/decision`,{approve,annualRate:approve?Number(annualRate)/100:null,reason:reason.trim()});const rows=await creditRead(`/contracts/${detail.contract_id}/extensions`);if(ticket===generation.current){setSections(old=>({...old,extensions:rows}));setNotice('연장 심사 결과를 저장했습니다.');}});
  }
  async function recover(row) { if(!reason.trim()){setError('확인 근거와 처리 사유를 입력해 주세요.');return;}
    if(!window.confirm('은행의 확정 결과를 조회하여 복구합니다. 신규 은행 지급을 실행하지 않습니다. 진행할까요?'))return;
    await action(async ticket=>{await creditWrite(`/funding/${row.intent_id}/recover`,{reason:reason.trim()});const rows=await creditRead(`/contracts/${detail.contract_id}/transactions`);if(ticket===generation.current){setSections(old=>({...old,transactions:rows}));setNotice('확정된 은행 결과에 대한 복구·대사를 완료했습니다.');}});
  }
  const rows = (tab === 'applications' ? applications : contracts).filter(r => !filter || r.status === filter);
  return <section className="credit-desk">
    <div className="credit-heading"><div><p>Fink! 여신 업무</p><h1>마이너스통장 관리</h1></div><button disabled={busy} onClick={()=>action(refresh)}>새로고침</button></div>
    <p className="credit-muted">서버가 조회한 최근 목록 기준입니다. 실제 승인 권한과 고객 소유권은 요청마다 서버에서 확인합니다.</p>
    <div className="credit-tabs"><button aria-pressed={tab==='applications'} onClick={()=>{setTab('applications');setDetail(null);setSelected(null);setFilter('');}} disabled={busy}>신청 심사 ({applications.length})</button><button aria-pressed={tab==='contracts'} onClick={()=>{setTab('contracts');setDetail(null);setSelected(null);setFilter('');}} disabled={busy}>계약 관리 ({contracts.length})</button>
      <select aria-label="상태 필터" value={filter} onChange={e=>setFilter(e.target.value)}><option value="">조회 범위 전체</option><option value="SUBMITTED">심사 대기</option><option value="APPROVED">승인</option><option value="REJECTED">반려</option><option value="ACTIVE">이용 중</option><option value="CLOSED">종료</option></select></div>
    {error && <div role="alert" className="credit-error">{error}</div>}{notice && <div role="status" className="credit-notice">{notice}</div>}{busy && <p role="status">조회·처리 중입니다. 잠시 기다려 주세요.</p>}
    <div className="credit-workspace"><div className="credit-table-wrap"><table><thead><tr><th>{tab==='applications'?'고객 번호':'계약 참조'}</th><th>한도</th><th>상태</th><th>상세</th></tr></thead><tbody>
      {rows.map(r=><tr key={r.application_id||r.contract_id} className={selected && (r.application_id||r.contract_id)===(selected.application_id||selected.contract_id)?'selected':''}><td>{r.platform_subject ?? String(r.contract_id).slice(0,8)}</td><td>{creditMoney(r.requested_limit??r.agreed_limit)}</td><td><span className="credit-status">{creditState(r.status)}</span></td><td><button disabled={busy} onClick={()=>show(r)}>조회</button></td></tr>)}
      {!rows.length && <tr><td colSpan="4">조회할 내역이 없습니다.</td></tr>}
    </tbody></table></div>
    <article className="credit-detail">{!detail ? <p>목록에서 상세 조회를 선택해 주세요.</p> : <>
      <h2>{tab==='applications'?'신청 상세':'계약 상세'}</h2><dl><dt>상태</dt><dd>{creditState(detail.status)}</dd>
      <dt>{tab==='applications'?'희망 한도':'약정 한도'}</dt><dd>{creditMoney(detail.requested_limit??detail.agreed_limit)}</dd>
      {tab==='applications' ? <><dt>추천 한도</dt><dd>{creditMoney(detail.recommended_limit)}</dd><dt>추천 연이율</dt><dd>{rate(detail.recommended_rate)}</dd><dt>심사 근거</dt><dd>{detail.recommendation_reason || '확인할 근거가 없습니다.'}</dd><dt>승인 한도</dt><dd>{creditMoney(detail.approved_limit)}</dd><dt>승인 연이율</dt><dd>{rate(detail.approved_rate)}</dd></> : <><dt>이용 원금</dt><dd>{creditMoney(detail.used_principal)}</dd><dt>가용 한도</dt><dd>{creditMoney(detail.available_limit)}</dd><dt>만기</dt><dd>{date(detail.effective_maturity??detail.maturity_date)}</dd></>}
      </dl>
      {approver ? <div className="credit-form"><h3>{tab==='applications'?'심사 조건':'연장 심사·확인 복구'}</h3>{tab==='applications' && <label>승인 한도 (원)<input type="number" min="500000" max="30000000" step="100000" value={limit} onChange={e=>setLimit(e.target.value)} disabled={busy}/></label>}
      <label>승인 연이율 (%)<input type="number" min="0" max="12" step="0.01" value={annualRate} onChange={e=>setAnnualRate(e.target.value)} disabled={busy}/></label><label>심사·확인 사유<textarea value={reason} onChange={e=>setReason(e.target.value)} disabled={busy}/></label>
      {tab==='applications' && detail.status==='SUBMITTED' && <div className="credit-actions"><button disabled={busy} onClick={()=>decide(true)}>조건 승인</button><button className="secondary" disabled={busy} onClick={()=>decide(false)}>반려</button></div>}</div> : <p className="credit-muted">현재 서버가 확인한 최종 승인·복구 권한이 없습니다. 조회만 이용할 수 있습니다.</p>}
      {tab==='applications' && <><h3>심사 이력</h3>{(sections.reviews||[]).map((r,i)=><p key={r.review_id||i}>{date(r.decided_at)} · {r.reason} · {r.decision==='APPROVED'?'승인':r.decision==='REJECTED'?'반려':'처리 이력'}</p>)}</>}
      {tab==='contracts' && <>
       <h3>청구·미납</h3>{(sections.invoices||[]).map(r=><div className="credit-record" key={r.invoice_id}>{date(r.effective_due??r.due_date)}<dl><dt>일반이자 미납</dt><dd>{creditMoney(r.normal_unpaid)}</dd><dt>연체이자 미납</dt><dd>{creditMoney(r.overdue_unpaid)}</dd></dl></div>)}
       <h3>거래·미확정 상태</h3>{(sections.transactions||[]).map(r=><div className="credit-record" key={r.intent_id}><strong>{({DRAW:'인출',GENERAL_REPAY:'일반 상환',AUTO_INTEREST:'자동 이자 납부'})[r.kind]||'금융 거래'}</strong><p>{creditState(r.state)} · {creditMoney(r.amount)}</p><p>원금 충당 {creditMoney(r.principal_paid)} / 일반이자 {creditMoney(r.normal_paid)} / 연체이자 {creditMoney(r.overdue_paid)}</p>{approver&&r.state==='REVIEW_REQUIRED'&&<button disabled={busy} onClick={()=>recover(r)}>은행 결과 확인 복구</button>}</div>)}
       <h3>금리 이력</h3>{(sections.rates||[]).map((r,i)=><p key={r.rate_id||i}>{date(r.effective_date)} · {rate(r.annual_rate)}</p>)}
       <h3>만기 연장</h3>{(sections.extensions||[]).map(e=><div className="credit-record" key={e.extension_id}><p>{creditState(e.status)} · 새 만기 {date(e.new_maturity)} · {rate(e.annual_rate)}</p><p>{e.reason}</p>{approver&&e.status==='REQUESTED'&&<div className="credit-actions"><button disabled={busy} onClick={()=>extension(e,true)}>연장 조건 승인</button><button disabled={busy} onClick={()=>extension(e,false)}>연장 반려</button></div>}</div>)}
      </>}
    </>}</article></div>
  </section>;
}
