"""Reproducible future cash-flow labels; disjoint clients and time cohorts. No DB/FDS access."""
import json
from pathlib import Path
from datetime import date,timedelta
import numpy as np
from sklearn.impute import SimpleImputer
from sklearn.preprocessing import StandardScaler
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import average_precision_score,roc_auc_score,precision_recall_fscore_support,confusion_matrix,brier_score_loss
from lightgbm import LGBMClassifier
from .features import FEATURES,extract

ARTIFACTS=Path(__file__).resolve().parents[2]/'.local/credit-risk'
VERSION='synthetic-cashflow-v1'

def simulate(seed,count,start,offset):
    rng=np.random.default_rng(seed);samples=[];labels=[];ids=[];excluded=0
    for client in range(count):
        limit=int(rng.integers(5,101))*100000;cash=float(rng.uniform(1000,300000));principal=float(rng.uniform(0,.9)*limit)
        income=float(rng.uniform(20000,80000));spend=income*rng.uniform(.65,1.25);fragility=rng.uniform(.05,.6)
        rate=rng.uniform(.02,.12);unpaid=0.;overdue=False;daily=[];future_new=False;at_cutoff=False
        age=int(rng.choice([15,45,90],p=[.1,.1,.8]));begin=90-age
        for d in range(120):
            inflow=max(0,income*rng.lognormal(-.15,.55)) if rng.random()>.08 else 0.
            outflow=max(0,spend*rng.lognormal(-.15,.55))
            if rng.random()<fragility*.06:outflow+=rng.uniform(20000,400000)
            cash+=inflow-outflow;draw=repay=charged=paid=0.
            if cash<0 and not overdue:
                draw=min(-cash,limit-principal);principal+=draw;cash+=draw
            if cash>income*2 and rng.random()<.45:
                repay=min(principal,max(0,cash-income));cash-=repay;principal-=repay
            if d%30==29:charged=round(principal*rate/12);unpaid+=charged
            if unpaid>0:
                paid=min(unpaid,max(0,cash));cash-=paid;unpaid-=paid
            was=overdue
            if unpaid<=0:overdue=False
            elif d%30==0:overdue=True
            if d>=90 and overdue and not was:future_new=True
            if d==89:at_cutoff=overdue
            daily.append(dict(date=(start+timedelta(days=d)).isoformat(),limit=limit,principal=round(principal),draw=round(draw),repay=round(repay),
                draw_count=int(draw>0),repay_count=int(repay>0),cash_in=round(inflow),cash_out=round(outflow),interest_charged=charged,interest_paid=paid,unpaid_interest=unpaid,overdue=overdue))
        if at_cutoff:excluded+=1;continue
        asof=(start+timedelta(days=89)).isoformat()
        features=extract(daily[begin:],asof,(start+timedelta(days=365)).isoformat())
        samples.append([features[k] for k in FEATURES]);labels.append(int(future_new));ids.append(offset+client)
    return np.asarray(samples,dtype=float),np.asarray(labels),ids,excluded

def metrics(y,p,t):
    prediction=p>=t;precision,recall,f1,_=precision_recall_fscore_support(y,prediction,average='binary',zero_division=0)
    return dict(pr_auc=float(average_precision_score(y,p)),roc_auc=float(roc_auc_score(y,p)),precision=float(precision),recall=float(recall),f1=float(f1),
        confusion_matrix=confusion_matrix(y,prediction).tolist(),brier=float(brier_score_loss(y,p)),positive_rate=float(y.mean()),count=len(y))

def main():
    splits=[simulate(610+i,n,date(year,1,1),i*10000) for i,(n,year) in enumerate([(1200,2022),(400,2024),(400,2026)])]
    (x,y,ids,_),(v,vy,vi,_),(test,ty,ti,_)=splits
    assert not set(ids)&set(vi) and not set(ids)&set(ti) and not set(vi)&set(ti)
    imputer=SimpleImputer(strategy='median',keep_empty_features=True);x=imputer.fit_transform(x);v=imputer.transform(v);test=imputer.transform(test)
    scaler=StandardScaler().fit(x)
    lr=LogisticRegression(max_iter=500,class_weight='balanced',random_state=610).fit(scaler.transform(x),y)
    gbm=LGBMClassifier(n_estimators=80,num_leaves=7,max_depth=3,min_child_samples=35,learning_rate=.05,class_weight='balanced',verbosity=-1,n_jobs=2,random_state=610).fit(x,y)
    val={'logistic':lr.predict_proba(scaler.transform(v))[:,1],'lightgbm':gbm.predict_proba(v)[:,1]}
    selected=max(val,key=lambda k:average_precision_score(vy,val[k]))
    threshold=max(np.arange(.1,.91,.05),key=lambda t:metrics(vy,val[selected],t)['f1'])
    predictions={'logistic':lr.predict_proba(scaler.transform(test))[:,1],'lightgbm':gbm.predict_proba(test)[:,1]}
    report=dict(version=VERSION,seed=610,features=FEATURES,selected=selected,threshold=float(threshold),
        validation={k:metrics(vy,p,threshold) for k,p in val.items()},test={k:metrics(ty,p,threshold) for k,p in predictions.items()},
        generation={'requested_clients':[1200,400,400],'days':120,'observation_max':90,'future_days':30,'split_years':[2022,2024,2026],
            'excluded_current_overdue':[s[3] for s in splits],'no_repeated_clients':True,'label':'New overdue transition from future simulated unpaid interest, not feature thresholds'},
        limitations=['SYNTHETIC_ONLY','NOT_CALIBRATED_REAL_CUSTOMER_PROBABILITY','NO_REAL_INCOME_DSR_OR_CREDIT_DATA'])
    ARTIFACTS.mkdir(parents=True,exist_ok=True)
    gbm.booster_.save_model(str(ARTIFACTS/'lightgbm.txt'))
    lr_data={'coef':lr.coef_[0].tolist(),'intercept':float(lr.intercept_[0]),'mean':scaler.mean_.tolist(),'scale':scaler.scale_.tolist()}
    (ARTIFACTS/'logistic.json').write_text(json.dumps(lr_data),encoding='utf-8')
    (ARTIFACTS/'preprocessing.json').write_text(json.dumps({'features':FEATURES,'medians':imputer.statistics_.tolist()}),encoding='utf-8')
    (ARTIFACTS/'evaluation.json').write_text(json.dumps(report,indent=2),encoding='utf-8')
    print(json.dumps(report))

if __name__=='__main__':main()
