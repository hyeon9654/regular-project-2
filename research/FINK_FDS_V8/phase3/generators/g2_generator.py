from .account_profile import *
from .behavior_drift import calendar
from .scenario_engine import intervene

def make_role(stage,seed,role,rate,profiles_table):
    d=slots(stage,seed,role,profiles_table)
    a=profiles_table.iloc[d.account.values].reset_index(drop=True)
    d=calendar(d,a,seed,role)
    n=len(d)
    c=d.account.to_numpy()
    d['base']=a.base
    r=rng(seed,role,'amount')
    x=a.base.to_numpy()*r.lognormal(0,a.sd.to_numpy())*d.factor.to_numpy()
    x[r.random(n)<a.large.to_numpy()]*=5
    x[d.regular]=5000000
    d['amount']=np.clip(x.round(),100,50000000).astype('int64')
    u=rng(seed,role,'type').random(n)
    transfer=(u<a.transfer.to_numpy())|d.regular.to_numpy()|((d.drift=='payee')&(d.time>=127*DAY)).to_numpy()
    if role=='warmup': transfer|=d['rank'].to_numpy()==0
    d['kind']=np.where(transfer,'이체',np.where(u<(1+a.transfer.to_numpy())/2,'출금','입금'))
    fresh=transfer&(rng(seed,role,'recipient').random(n)>a.repeat.to_numpy())&~d.regular.to_numpy()
    if role=='warmup': fresh&=d['rank'].to_numpy()!=0
    new=(d.drift=='payee')&(d.time>=127*DAY)
    d['fresh']=fresh&~new
    key=(['warmup']+P['roles']+['update']).index(role)
    d['recipient']=np.where(transfer,c*100000+np.where(new,2,np.where(fresh,100+key*5000+d['rank'],1)),-1)
    d['request']=np.arange(n)+key*1000000+seed*10000000
    d['opportunity_time']=d.time
    return intervene(d,seed,role,rate)

def generate(stage,seed,fit_rate=.1,partial=False):
    pr=profiles(P[stage]['accounts'],seed)
    parts=[]
    for role,rate in zip(['warmup']+P['roles']+['update'],[0,fit_rate]+P['positive'][1:]+[.1]):
        parts.append(make_role(stage,seed,role,rate,pr))
        if partial and role=='fit': break
    return order(pd.concat(parts,ignore_index=True)),pr
