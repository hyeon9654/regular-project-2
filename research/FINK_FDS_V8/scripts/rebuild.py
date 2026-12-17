from data import *
from fds.legacy import rebuild_legacy
from fds.features import compute_features
from fds.personal import generate

raw,a,b=load()
x=raw[['amount','created_at','processed_at','request_type','account_id','status','to_account_no']]
checks=[]
for scope,events,d in [('full',x,pd.concat([a,b])),('prefix',x[x.created_at<=a.created_at.max()],a)]:
    print(scope,len(events))
    values=pd.concat([rebuild_legacy(events),compute_features(events),generate(events)[0]],axis=1)
    for col in values:
        diff=~np.isclose(values.loc[d.index,col],d[col],equal_nan=True,rtol=1e-7,atol=1e-8)
        for (split,y),part in d.assign(diff=diff).groupby(['split','target'],observed=True):
            checks.append(dict(scope=scope,split=split,target=y,feature=col,n=len(part),mismatch=part['diff'].sum()))
    save('rebuild',checks)
print(pd.DataFrame(checks).query('mismatch>0').head(12))
