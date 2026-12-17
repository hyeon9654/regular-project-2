from generators.account_profile import *
from generators.feedback_engine import feedback,confirmed_history

inputs=['amount','kind','hour','minute','weekday','prior_count','prior_mean','gap_s','recipient_prior','sin_time','cos_time']
raw=['request','account','time','kind','amount','recipient']
def features(d):
    g=d.groupby('account')
    x=d[['request','amount','kind','hour']].copy()
    x['minute']=(d.time%3600//60).astype(int)
    x['weekday']=(d.time//DAY%7).astype(int)
    x['prior_count']=g.cumcount()
    x['prior_mean']=(g.amount.cumsum()-d.amount)/x.prior_count.replace(0,np.nan)
    x['gap_s']=g.time.diff()
    x['recipient_prior']=d.groupby(['account','recipient']).cumcount().where(d.recipient>=0)
    theta=d.time%DAY*(2*np.pi/DAY)
    x['sin_time']=np.sin(theta)
    x['cos_time']=np.cos(theta)
    for w,c in histories(d).items():
        x[f'n_{w}m']=np.where(d.age*DAY>=w*60,c,np.nan)
    return x

def check(d,stage,seed,key):
    f=feedback(d,seed)
    x=features(d)
    h=confirmed_history(d,f)
    assert d[raw].notna().all().all() and d.request.is_unique
    assert pd.api.types.is_integer_dtype(d.amount) and d.amount.gt(0).all()
    assert pd.api.types.is_integer_dtype(d.request) and d.account.ge(0).all()
    assert d.kind.isin(['입금','출금','이체']).all() and ((d.kind=='이체')==(d.recipient>=0)).all()
    assert (d.time>=d.lo*DAY).all() and (d.time<d.hi*DAY).all()
    assert not d.duplicated(['account','time']).any() and (x.gap_s.dropna()>0).all()
    assert x.prior_mean.isna().equals(x.prior_count.eq(0))
    assert x.recipient_prior.isna().equals(d.recipient.eq(-1))
    assert not set(x.columns)-set(inputs+['request']+[f'n_{w}m' for w in P['windows_minutes']])
    assert d.scenario.str.startswith('F').equals(d.target.eq(1))
    assert (x.loc[d.scenario.eq('F7'),'recipient_prior']>0).all()
    assert (x.loc[d.scenario.isin(['F4','F5']),'recipient_prior']==0).all()
    assert (x.loc[d.scenario.isin(['N6','F3']),'gap_s']<=91).all()
    seen=d.role!='comparison'
    assert not d.loc[seen,'scenario'].isin(['N8','F5']).any()
    assert not set(d.account[seen])&set(d.account[d.env=='unseen_account'])
    assert not set(d.account[d.role=='update'])&set(d.account[d.role!='update'])
    assert not ((d.drift=='abrupt')&seen).any()
    # Unseen joint shock signature. Also count close observed cases for review.
    signature=(d.amount>=20000000)&(d.amount>=15*d.base)&d.hour.between(1,5)&(x.recipient_prior==0)
    assert not (seen&signature).any()
    assert signature[d.scenario=='F5'].all()
    assert (d.scenario!='F7').where(~d.hour.between(9,16),True).all()
    final=f.state.isin(['normal','fraud'])
    assert f.available.notna().equals(final) and f.confirmed.notna().equals(final)
    assert (f.state[final].eq('fraud')==d.target[final].eq(1)).all()
    assert (f.available[final]>f.confirmed[final]).all() and (f.confirmed[final]>f.reviewed[final]).all()
    assert (f.selected.dropna()>f.transaction[f.selected.notna()]).all()
    assert (f.reviewed.dropna()>f.selected[f.reviewed.notna()]).all()
    assert (f.appealed.dropna()>f.selected[f.appealed.notna()]).all()
    assert (f.appealed.dropna()<f.reviewed[f.appealed.notna()]).all()
    assert (h.normal_count+h.fraud_count<=x.prior_count).all()
    # Independent reference for selected complete account timelines, including every special case.
    account_rows=d.groupby('account').indices
    sample=set(d.account[d.scenario=='N2'])|set(d.account.sample(min(40,len(d)),random_state=seed))
    for account in sample:
        ids=account_rows[account]
        t=d.time.values[ids]
        assert np.array_equal(d.prior7.values[ids],np.arange(len(t))-np.searchsorted(t,t-7*DAY))
        for state,col in [('normal','normal_count'),('fraud','fraud_count')]:
            actual=f.available.values[ids][f.state.values[ids]==state]
            assert np.array_equal(h[col].values[ids],np.searchsorted(np.sort(actual),t))
    prefix=d.time<90*DAY
    xx=features(d[prefix].reset_index(drop=True))
    pd.testing.assert_frame_equal(x[prefix].reset_index(drop=True),xx)
    early=f[prefix].copy()
    early.loc[early.available>=90*DAY,'state']='pending'
    pd.testing.assert_frame_equal(h[prefix].reset_index(drop=True),confirmed_history(
        d[prefix].reset_index(drop=True),early.reset_index(drop=True)))
    assert f.equals(feedback(d,seed))
    return f,x,h

def store_group(d,f,x,h,dest):
    dest.mkdir(parents=True,exist_ok=True)
    audit=['request','target','scenario','drift','change_at','duration','phase','base','rank','pos','length','regular','opportunity_time']
    frames=dict(transactions=d[raw],split=d[['request','account','role','env']],audit=d[audit],
        features=x,feedback=f,confirmed_history=h,labels=f.loc[f.available.notna(),['request','available','state']].sort_values('available'))
    for name,frame in frames.items():
        path=dest/(name+'.parquet')
        frame.to_parquet(path,index=False,compression='zstd')
        pd.testing.assert_frame_equal(pd.read_parquet(path),frame.reset_index(drop=True))

def summaries(d,f,x,h,prefix):
    def save(name,frame):
        frame.to_csv(f'results/{prefix}_{name}.csv',index=False,encoding='utf-8-sig')
    save('counts',d.groupby(['role','env','scenario','target']).agg(n=('request','size'),accounts=('account','nunique'),
        high=('amount',lambda s:sum(s>5000000)),median=('amount','median')).reset_index())
    save('drift',d.groupby(['drift','phase','target']).agg(n=('request','size'),accounts=('account','nunique'),median=('amount','median')).reset_index())
    save('feedback',f.assign(role=d.role,target=d.target,high=d.amount>5000000).groupby(['role','target','high','state']).agg(
        n=('request','size'),selected=('selected','count'),appeals=('appealed','count')).reset_index())
    windows=[]
    for role,g in d.groupby('role'):
        for w in P['windows_minutes']:
            val=x.loc[g.index,f'n_{w}m']
            windows.append(dict(role=role,minutes=w,total=len(g),insufficient_age=val.isna().sum(),
                sparse=(val<5).sum(),eligible5=(val>=5).sum(),eligible10=(val>=10).sum()))
    save('windows',pd.DataFrame(windows))
    a=d.groupby('account').agg(n=('time','size'),start=('time','min'),end=('time','max'),median=('amount','median'),
        mean=('amount','mean'),sd=('amount','std'),high=('amount',lambda s:sum(s>5000000)),types=('kind','nunique'))
    a['days']=(a.end-a.start)/DAY
    save('accounts',a.reset_index())
    special=(d.scenario=='N2')&(d.base==50000)&(d.amount==20000000)
    save('special',f[special].assign(prior_mean=x.prior_mean[special],previous_normal_high=h.normal_high_count[special]))
    return dict(n=len(d),positive=int(d.target.sum()),accounts=int(d.account.nunique()),special=int(special.sum()))
