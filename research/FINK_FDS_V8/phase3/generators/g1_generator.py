from .account_profile import *
from functools import lru_cache

@lru_cache
def template():
    src=Path.home()/'FINK_FDS_Research/FINK_FDS_V3/data/personal_features.parquet'
    x=pd.read_parquet(src,columns=['target','amount','request_type','created_at'],filters=[('split','=','train')])
    assert len(x)==210000
    return [g.reset_index(drop=True) for _,g in x.groupby('target')]

def generate(stage,seed):
    a=profiles(P[stage]['accounts'],seed)
    parts=[]
    for role,rate in zip(['warmup']+P['roles'],[0]+P['positive']):
        d=slots(stage,seed,role,a)
        n=len(d)
        y=labels(seed,role,n,rate)
        d['target']=y
        d['time']=((d.lo+(d.hi-d.lo)*d.frac)*DAY).astype('int64')
        d['amount']=0
        d['kind']=''
        for k,pop in enumerate(template()):
            ix=y==k
            j=rng(seed,role,'template',k).integers(len(pop),size=ix.sum())
            g=pop.iloc[j]
            d.loc[ix,'amount']=g.amount.to_numpy(dtype='int64')
            d.loc[ix,'kind']=g.request_type.astype(str).to_numpy()
        offset=rng(seed,role,'receiver').choice([499,853,499,703],n)
        d['recipient']=np.where(d.kind=='이체',d.account+offset,-1)
        d['request']=np.arange(n)+len(parts)*1000000+seed*10000000
        parts.append(d)
    return order(pd.concat(parts,ignore_index=True))
