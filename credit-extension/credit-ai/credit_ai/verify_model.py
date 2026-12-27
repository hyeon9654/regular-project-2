"""Reproduce frozen test metrics without refitting or selecting another model."""
import json,os
from datetime import date
import numpy as np
from .train import simulate,metrics,ARTIFACTS

def main():
    report=json.loads((ARTIFACTS/'evaluation.json').read_text(encoding='utf-8'))
    prep=json.loads((ARTIFACTS/'preprocessing.json').read_text(encoding='utf-8'))
    model=json.loads((ARTIFACTS/'logistic.json').read_text(encoding='utf-8'))
    x,y,_,_=simulate(612,400,date(2026,1,1),20000)
    x=np.where(np.isnan(x),np.array(prep['medians']),x)
    p=1/(1+np.exp(-np.clip(((x-np.array(model['mean']))/np.array(model['scale']))@np.array(model['coef'])+model['intercept'],-700,700)))
    full=metrics(y,p,report['threshold'])
    for key in ['pr_auc','roc_auc','precision','recall','f1','brier']:assert abs(full[key]-report['test']['logistic'][key])<1e-10,key
    eligible=x[:,prep['features'].index('observed_days')]>=60
    out={'original_test_reproduced':True,'model_selection_unchanged':report['selected'],'fixed_threshold':report['threshold'],
        'full_test':full,'serving_eligible_test':metrics(y[eligible],p[eligible],report['threshold']),'abstention_fraction':float(1-eligible.mean())}
    (ARTIFACTS/'serving-evaluation.json').write_text(json.dumps(out,indent=2),encoding='utf-8');print(json.dumps(out))

if __name__=='__main__':main()
