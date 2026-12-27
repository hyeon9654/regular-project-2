import json
from functools import lru_cache
from datetime import datetime,timezone
from uuid import uuid4
import os
import numpy as np
from .features import FEATURES,extract,summarize
from pathlib import Path
ARTIFACTS=Path(__file__).resolve().parents[2]/'.local/credit-risk'

@lru_cache(maxsize=1)
def load_model():
    if os.getenv('CREDIT_AI_ENABLED')!='true':raise RuntimeError('MODEL_DISABLED')
    report=json.loads((ARTIFACTS/'evaluation.json').read_text(encoding='utf-8'))
    prep=json.loads((ARTIFACTS/'preprocessing.json').read_text(encoding='utf-8'))
    if prep['features']!=FEATURES or report['features']!=FEATURES:raise RuntimeError('FEATURE_VERSION_MISMATCH')
    if len(prep['medians'])!=len(FEATURES) or not np.isfinite(prep['medians']).all():raise RuntimeError('PREPROCESSING_INVALID')
    if report['selected']=='logistic':
        model=json.loads((ARTIFACTS/'logistic.json').read_text(encoding='utf-8'))
        if any(len(model[k])!=len(FEATURES) or not np.isfinite(model[k]).all() for k in ['coef','mean','scale']) or min(model['scale'])<=0:raise RuntimeError('MODEL_SHAPE_INVALID')
    else:
        import lightgbm as lgb
        model=lgb.Booster(model_file=str(ARTIFACTS/'lightgbm.txt'))
    return report,prep,model

def analyze(contract_id,asof,maturity,records,current_overdue,context=None):
    report,prep,model=load_model();f=extract(records,asof,maturity);summary=summarize(f,current_overdue)
    result={'analysis_id':str(uuid4()),'contract_id':str(contract_id),'as_of':asof,'observed_days':f.get('observed_days') or 0,
     'model_version':report['version'],'score':None,'band':'CURRENT_OVERDUE' if current_overdue else 'INSUFFICIENT',
     'features':f,'summary':summary,'created_at':datetime.now(timezone.utc).isoformat(),'scope':'SYNTHETIC_TRAINED_EDUCATIONAL_ONLY'}
    daily=sorted([r for r in records if 0<=(date_from_iso(asof)-date_from_iso(r['date'])).days<90],key=lambda r:r['date'])
    daily=[dict(r,utilization=r['principal']/r['limit']) for r in daily]
    monthly=[]
    for month in sorted({r['date'][:7] for r in daily}):
        rows=[r for r in daily if r['date'].startswith(month)]
        aggregate={'month':month,'observed_days':len(rows)}
        aggregate.update(principal_end=rows[-1]['principal'],principal_mean=float(np.mean([r['principal'] for r in rows])),
            utilization_mean=float(np.mean([r['utilization'] for r in rows])),utilization_max=max(r['utilization'] for r in rows))
        for key in ['draw','repay','draw_count','repay_count','cash_in','cash_out','gross_cash_in','gross_cash_out','interest_charged','interest_paid']:
            values=[r[key] for r in rows if r.get(key) is not None];aggregate[key]=sum(values) if values else None
        monthly.append(aggregate)
    result['report']={'daily':daily,'monthly':monthly,'context':context or {},'redraw_definition':'DRAWS_1_TO_7_CALENDAR_DAYS_AFTER_REPAYMENT',
       'flow_classification':'GROSS_FLOWS_INCLUDE_LOANS; MODEL_CASH_FEATURES_EXCLUDE_KNOWN_LOAN_MOVEMENTS; REMAINDER_UNCLASSIFIED_NOT_VERIFIED_INCOME'}
    result['report']['context'].update(confirmed_unpaid_interest=f.get('unpaid_interest'),next_scheduled_amount=None,
        next_amount_status='NOT_ESTIMATED; USE_CONFIRMED_INVOICE_FOR_PAYMENT')
    if current_overdue or result['observed_days']<60:return result
    x=np.array([np.nan if f[k] is None else f[k] for k in FEATURES],dtype=float)
    x=np.where(np.isnan(x),np.array(prep['medians']),x)
    if report['selected']=='logistic':
        contributions=(x-np.array(model['mean']))/np.array(model['scale'])*np.array(model['coef'])
        score=float(1/(1+np.exp(-np.clip(contributions.sum()+model['intercept'],-700,700))))
        kind='LINEAR_LOG_ODDS_CONTRIBUTIONS'
    else:
        score=float(model.predict(x.reshape(1,-1))[0]);contributions=model.predict(x.reshape(1,-1),pred_contrib=True)[0][:-1];kind='LIGHTGBM_NATIVE_CONTRIBUTIONS'
    result.update(score=score,band='HIGH' if score>=report['threshold'] else 'MEDIUM' if score>=report['threshold']/2 else 'LOW',
        explanation_method=kind,risk_band_policy={'high':report['threshold'],'medium':report['threshold']/2,'source':'VALIDATION_F1_HIGH; EDUCATIONAL_HALF_THRESHOLD_MEDIUM'},
        risk_factors=[{'feature':FEATURES[i],'contribution':float(contributions[i]),'direction':'INCREASES_MODEL_SCORE' if contributions[i]>0 else 'DECREASES_MODEL_SCORE'} for i in np.argsort(-abs(contributions))[:5]])
    return result

def date_from_iso(value):
    from datetime import date
    return date.fromisoformat(value)
