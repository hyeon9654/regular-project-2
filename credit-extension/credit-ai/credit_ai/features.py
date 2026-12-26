"""One feature contract for synthetic and read-only real observations. No future rows."""
from datetime import date,timedelta
import numpy as np

FEATURES=['limit','principal','utilization','mean_util30','mean_util90','max_util','used_days','high_util_days',
 'principal_trend','draw_count','draw_total','repay_count','repay_total','mean_draw','mean_repay','redraw_count',
 'days_since_repay','cash_in','cash_out','interest_charged','interest_paid','interest_trend','unpaid_interest',
 'past_overdue_days','days_to_maturity','observed_days']

def extract(records,as_of,maturity):
    end=date.fromisoformat(as_of);start=end-timedelta(days=89)
    rows=sorted([r for r in records if start<=date.fromisoformat(r['date'])<=end],key=lambda r:r['date'])
    if len({r['date'] for r in rows})!=len(rows):raise ValueError('Duplicate daily observation')
    if not rows:return {k:None for k in FEATURES}
    def values(key):return [r[key] for r in rows if r.get(key) is not None]
    def total(key):
        a=values(key);return float(sum(a)) if a else None
    utilization=[r['principal']/r['limit'] for r in rows if r.get('principal') is not None and r.get('limit',0)>0]
    recent=[r['principal']/r['limit'] for r in rows if date.fromisoformat(r['date'])>end-timedelta(days=30) and r.get('principal') is not None and r.get('limit',0)>0]
    draw=[r.get('draw',0) for r in rows if (r.get('draw') or 0)>0];repay=[r.get('repay',0) for r in rows if (r.get('repay') or 0)>0]
    repayment_dates=[date.fromisoformat(r['date']) for r in rows if (r.get('repay') or 0)>0]
    redraw=sum(r.get('draw_count') or 0 for r in rows if (r.get('draw') or 0)>0 and any(0<(date.fromisoformat(r['date'])-d).days<=7 for d in repayment_dates))
    p=values('principal');charges=values('interest_charged');last=rows[-1]
    dc=total('draw_count');rc=total('repay_count')
    result=dict(zip(FEATURES,[last.get('limit'),last.get('principal'),utilization[-1] if utilization else None,
     float(np.mean(recent)) if recent else None,float(np.mean(utilization)) if utilization else None,max(utilization) if utilization else None,
     sum(x>0 for x in p),sum(x>=.8 for x in utilization),float(np.mean(p[-7:])-np.mean(p[:7])) if len(p)>=14 else None,
     dc,sum(draw) if values('draw') else None,rc,sum(repay) if values('repay') else None,sum(draw)/dc if dc else None,sum(repay)/rc if rc else None,redraw if dc is not None else None,
     (end-max(repayment_dates)).days if repayment_dates else None,total('cash_in'),total('cash_out'),total('interest_charged'),total('interest_paid'),
     float(sum(charges[-30:])-sum(charges[-60:-30])) if len(charges)>=60 else None,last.get('unpaid_interest'),
     sum(bool(r.get('overdue')) for r in rows) if values('overdue') else None, (date.fromisoformat(maturity)-end).days,len(rows)]))
    return result

def summarize(features,current_overdue=False):
    n=features.get('observed_days') or 0;messages=[]
    if n<30:messages.append('INSUFFICIENT_OBSERVATION_HISTORY')
    if (features.get('mean_util30') or 0)>=.8:messages.append('PERSISTENT_HIGH_UTILIZATION')
    if (features.get('principal_trend') or 0)>0:messages.append('PRINCIPAL_INCREASE_OBSERVED')
    if (features.get('redraw_count') or 0)>2:messages.append('REPEATED_DRAWDOWN_AFTER_REPAYMENT')
    if (features.get('unpaid_interest') or 0)>0:messages.append('CHECK_INTEREST_PAYMENT_BALANCE')
    coverage=sum(v is not None for v in features.values())/len(FEATURES)
    if n<60 and n>=30:messages.append('LIMITED_OBSERVATION_HISTORY')
    if coverage<.7:messages.append('LIMITED_FEATURE_COVERAGE')
    if current_overdue:messages.append('CURRENT_OVERDUE_SEPARATE')
    texts={'INSUFFICIENT_OBSERVATION_HISTORY':'분석 가능한 금융 이력이 부족합니다.',
        'LIMITED_OBSERVATION_HISTORY':'미래 위험 점수를 제공하기에는 관측 기간이 짧습니다.',
        'LIMITED_FEATURE_COVERAGE':'일부 금융 정보가 확인되지 않아 해석에 주의가 필요합니다.',
        'PERSISTENT_HIGH_UTILIZATION':'관측 기간의 한도 소진율이 지속적으로 높습니다.',
        'PRINCIPAL_INCREASE_OBSERVED':'최근 관측된 사용 원금이 증가하고 있습니다.',
        'REPEATED_DRAWDOWN_AFTER_REPAYMENT':'상환 후 단기간에 재인출하는 패턴이 관측됩니다.',
        'CHECK_INTEREST_PAYMENT_BALANCE':'확정된 미납 이자와 납부 재원을 확인하세요.',
        'CURRENT_OVERDUE_SEPARATE':'현재 연체 상태는 미래 신규 연체 예측과 별도로 표시합니다.'}
    return {'data_sufficiency':'SUFFICIENT' if n>=60 and coverage>=.7 else 'LIMITED' if n>=30 else 'INSUFFICIENT','feature_coverage':coverage,
            'current_overdue':current_overdue,'observations':messages,'guidance':[{'code':m,'message':texts[m]} for m in messages],'explanation_method':'OBSERVED_RULES_NOT_SHAP',
            'cash_flow_scope':'CONFIRMED_ACCOUNT_FLOWS_NOT_INCOME_OR_CONSUMPTION'}
