from .account_profile import *

def feedback(d,seed):
    r=rng(seed,'review')
    n=len(d)
    t=d.time.to_numpy()
    high=d.amount.to_numpy()>5000000
    special=(d.scenario.eq('N2')&d.base.eq(50000)&d.amount.eq(20000000)).to_numpy()
    alerted=high|((d.hour.between(1,5))&(d.kind=='이체')).to_numpy()
    review=alerted|(r.random(n)<.05)
    selected=np.where(review,t+1,np.nan)
    appeal=np.where((review&(r.random(n)<.65))|special,t+60,np.nan)
    staff=np.where(review,t+600,np.nan)
    delay=rng(seed,'delay').choice(P['review_delays'],n)
    state=np.select([special,~review|(r.random(n)<.12),r.random(n)<.08,d.target.to_numpy()==1],
                    ['normal','pending','disputed','fraud'],default='normal')
    final=np.isin(state,['normal','fraud'])
    confirmed=np.where(final,staff+300+delay*DAY,np.nan)
    available=confirmed+r.integers(1,3601,n)
    return pd.DataFrame(dict(request=d.request,transaction=t,alerted=alerted,selected=selected,
           appealed=appeal,reviewed=staff,confirmed=confirmed,available=available,state=state,
           disputed_at=np.where(state=='disputed',staff+300,np.nan)))

def confirmed_history(d,f):
    # Sort by account then availability, and count only results strictly before scoring.
    def count(mask):
        events=f[mask].copy()
        events['account']=d.account[mask]
        events=events.sort_values(['account','available'])
        start=events.groupby('account').size().reindex(range(int(d.account.max())+1),fill_value=0)
        off=start.cumsum()-start
        available=events.available.to_numpy()+events.account.to_numpy()*500*DAY
        pos=np.searchsorted(available,d.time.to_numpy()+d.account.to_numpy()*500*DAY,side='left')
        return pos-off.to_numpy()[d.account.to_numpy()]
    return pd.DataFrame(dict(request=d.request,normal_count=count(f.state=='normal'),
        fraud_count=count(f.state=='fraud'),normal_high_count=count((f.state=='normal')&(d.amount>5000000))))
