"""Re-score saved models without fitting them again."""
from common import *

check(source)
b=read('validation')
prior=pd.read_csv(out/'scores.csv')
segments=pd.read_csv(out/'segments.csv')
for key in ['saved']+[f'ML06_{r}' for r in [1,3,5,10,20]]:
    model=lgb.Booster(model_file=str(v2/spec['path'])) if key=='saved' else lgb.Booster(
        model_str=(out/(key+'.txt')).read_text(encoding='utf8'))
    models[key]=(model,prior.loc[prior.name==key,'seconds'].iloc[0])
for rate in [1,3,5,10,15,20]:
    d=sample(b,2200,rate)
    assert d.target.sum()==22*rate
    for key in models:
        assess(key,d,'mix_'+str(rate))
for prev,new,file in [(prior,rows,'scores'),(segments,groups,'segments')]:
    pd.concat([prev[~prev.dataset.str.startswith('mix_')],pd.DataFrame(new)]).to_csv(
        out/(file+'.csv'),index=False)
