from scripts.load import *
from scripts.quality import features,raw
from generators.feedback_engine import confirmed_history

def sha(path):
    with Path(path).open("rb") as f:
        return hashlib.file_digest(f,"sha256").hexdigest()

def verify_source():
    old=json.loads(Path("metadata/recovered.json").read_text())
    assert __debug__ and all(sha(p)==v for p,v in old.items())
    assert sha("config/P3.2.md")==Path("config/P3.2.lock").read_text()
    for name in Path("results").glob("*_gate.json"):
        assert json.loads(name.read_text())["passed"]
    for stage in ['pilot','main']:
        for seed in P[stage]['seeds']:
            folder=Path('data/pilot' if stage=='pilot' else 'data/development')
            g=pd.read_parquet(folder/f'G1_{seed}.parquet')
            assert g.request.is_unique
            for role,n in zip(P['roles'],P[stage]['n']):
                assert g.role.eq(role).sum()==n
            if stage=='pilot':
                path=folder/f'G2_{seed}'
                a=pd.read_parquet(path/'audit.parquet')
                s=pd.read_parquet(path/'split.parquet')
                assert a.request.equals(s.request) and a.request.is_unique
                assert a.target[s.role=='comparison'].sum()==60
                print(seed,'pilot F5',sum(a.scenario=='F5'))
    print('source files',len(old))

def parquet(path,df):
    path=Path(path)
    path.parent.mkdir(parents=True,exist_ok=True)
    if not path.exists(): df.to_parquet(path,index=False,compression='zstd')
    pd.testing.assert_frame_equal(pd.read_parquet(path),df.reset_index(drop=True))

def save(name,df):
    path=Path('results')/(name+'.csv')
    text=df.to_csv(index=False,lineterminator='\n')
    if not path.exists(): path.write_text(text,encoding='utf-8')
    assert path.read_text(encoding='utf-8')==text

def extra():
    p=pd.read_parquet('metadata/main_82031_G2_profiles.parquet')
    p=p[(p.account<5000)&(p.env!='unseen_account')].reset_index(drop=True)
    r=rng(83210,'long')
    counts=np.maximum(12,r.poisson(p.activity/p.activity.mean()*42))
    idx=np.repeat(np.arange(len(p)),counts)
    n=len(idx)
    first=np.r_[True,np.diff(idx)>0]
    days=r.integers(-240,-30,n)
    days[first]=r.integers(-240,-210,first.sum())
    c=p.account.to_numpy()[idx]
    start=r.choice([.4,1.,1.6],len(p))[idx]
    scale=np.exp(np.log(start)*np.clip((-30-days)/180,0,1))
    hour=(r.normal(p.mu.values[idx],p.spread.values[idx])%24)
    t=days*DAY+hour*3600
    values=np.clip(np.round(p.base.values[idx]*scale*r.lognormal(0,p.sd.values[idx])),100,50000000).astype('int64')
    tr=r.random(n)<p.transfer.values[idx]
    to=np.where(tr,c*100000+np.where(r.random(n)<p.repeat.values[idx],1,30000+r.integers(1,10000,n)),-1)
    return pd.DataFrame(dict(request=930000000000+np.arange(n),account=c,time=t,
         amount=values,kind=np.where(tr,'이체',r.choice(['입금','출금'],n)),recipient=to,
         initial_scale=start,phase=np.where(days<-210,'before','transition')))

def add_age(g):
    g=g.sort_values(['account','time']).reset_index(drop=True)
    g['hour']=(g.time%DAY//3600).astype(int)
    g['age']=(g.time-g.groupby('account').time.transform('min'))/DAY
    return g

def inspect_windows(d,version):
    g=add_age(d)
    assert g.request.is_unique and g[raw].notna().all().all() and g.amount.gt(0).all()
    assert not g.duplicated(['account','time']).any()
    history=histories(g)
    tab=[]
    for role,sub in g.groupby('role'):
        i=sub.index
        for minutes,counts in history.items():
            full=g.age.values[i]*DAY>=minutes*60
            tab.append(dict(version=version,role=role,days=minutes/1440,n=len(i),
                full=full.sum(),insufficient=(~full).sum(),n5=sum(full&(counts[i]>=5)),
                n10=sum(full&(counts[i]>=10)),pct5=100*np.mean(full&(counts[i]>=5))))
    a=g.groupby('account').agg(first=('time','min'),last=('time','max'),transactions=('time','size'))
    a['span']=(a['last']-a['first'])/DAY
    a['fit_rows']=g[g.role=='fit'].groupby('account').size().reindex(a.index,fill_value=0)
    save(version+'_accounts',a.reset_index())
    print(version,'fit accounts',a[a.fit_rows>0].describe().loc[['min','50%','max']].round(2))
    return pd.DataFrame(tab)

def sequences(d,name):
    z=add_age(d)
    g=z.groupby('account')
    same=z.recipient.eq(g.recipient.shift()) & z.recipient.eq(g.recipient.shift(2)) & z.recipient.ge(0)
    past=z.groupby(['account','recipient']).time.shift(3)
    rest=g.time.shift(2)-past
    elapsed=z.time-g.time.shift(2)
    early=np.maximum(g.amount.shift(),g.amount.shift(2))
    out=[]
    for lab,days,cap,minimum,minutes in [('strict',30,50000,500000,30),('broad',14,100000,300000,60)]:
        ok=same&(rest>=days*DAY)&(elapsed<=minutes*60)&(early<=cap)&(z.amount>=minimum)
        for role,sub in z.groupby('role'):
            out.append(dict(source=name,signature=lab,role=role,n=len(sub),matches=ok[sub.index].sum()))
    return pd.DataFrame(out)

def feedback_test(d):
    path=Path('data/stress')
    t=pd.read_parquet(path/'transactions.parquet').merge(pd.read_parquet(path/'audit.parquet'),on='request')
    f=pd.read_parquet(path/'feedback.parquet')
    t=t.merge(f,on='request',how='inner',validate='one_to_one')
    candidates=t[(t.scenario=='N2')&(t.amount==20000000)]
    assert len(candidates)==60
    rows=[]
    for j,r in candidates.iterrows():
        sub=t[t.account==r.account]
        before=sub[sub.time<r.time]
        assert len(before)==15 and before.amount.eq(50000).all() and r.state=='normal'
        assert sub[sub.time>r.time].amount.eq(50000).all()
        times=[r.time-1,r.time,r.selected,r.appealed,r.reviewed,r.confirmed,r.available,r.available+1]
        assert np.isfinite(times).all() and np.all(np.diff(times)>0)
        check=pd.DataFrame({'account':r.account,'request':np.arange(8),'time':times})
        ledger=pd.concat([sub[['account','request','time','amount','state','available']],check],ignore_index=True)
        got=confirmed_history(ledger,ledger).normal_high_count.tail(8).tolist()
        assert got==[0]*7+[1]
        for step,time,value in zip(['before','request','selected','appealed','reviewed','confirmed','available_equal','after'],times,got):
            rows.append(dict(request=r.request,stage=step,time=time,normal_high_count=value))
    save('feedback_boundary',pd.DataFrame(rows))
    # Compare against an independent account-local search across every saved row.
    for state,col in [('normal','normal_count'),('fraud','fraud_count')]:
        ev=d[d.state==state].sort_values('available')[['account','available']].copy()
        ev['n']=ev.groupby('account').cumcount()+1
        q=pd.merge_asof(d[['account','time',col]].sort_values('time'),ev,left_on='time',right_on='available',by='account',allow_exact_matches=False)
        assert q.n.fillna(0).eq(q[col]).all()
    pending=d.target.eq(1)&d.state.isin(['pending','disputed'])
    assert d.available[pending].isna().all()
    active=d.available.notna()
    assert (d.state[active].eq('fraud')==d.target[active].eq(1)).all()
    print('feedback boundaries',len(rows),'unresolved positive rows',pending.sum())

def run():
    verify_source()
    d=primary()
    assert d[d.role.isin(P['roles'])].shape[0]==240000
    assert d[d.role=='comparison'].target.sum()==900
    feedback_test(d)
    e=extra()
    assert e.equals(extra()) and e.time.between(-240*DAY,-30*DAY,inclusive='left').all()
    assert set(e.account)==set(d.account[d.role=='fit'])
    print('additional',len(e),e.account.nunique())
    parquet('data/long/prehistory.parquet',e[raw])
    parquet('data/long/trajectory_audit.parquet',e[['request','initial_scale','phase']])
    keys=raw+['role']
    long=add_age(pd.concat([e[raw].assign(role='extended'),d[keys]],ignore_index=True))
    stats=pd.concat([inspect_windows(d[keys],'base'),inspect_windows(long,'long')])
    save('window_extension',stats)
    print(stats[(stats.role=='fit')&(stats.days>=7)].to_string(index=False))
    assert stats[(stats.version=='long')&(stats.role=='fit')&stats.days.isin([90,180])].pct5.ge(90).all()
    x=features(long)
    for w in [7,30,90,180,365]:
        value=long.set_index(pd.to_timedelta(long.time,unit='s')).groupby('account',sort=False).amount.rolling(
             str(w)+'d',closed='left',min_periods=5).mean().to_numpy()
        x[f'mean_{w}d']=np.where(long.age>=w,value,np.nan)
    assert x.loc[long.age<90,'mean_90d'].isna().all()
    assert x.loc[long.age<180,'mean_180d'].isna().all()
    parquet('data/long/features.parquet',x)
    # These records are observational only. They never receive artificial confirmations.
    parquet('data/long/split.parquet',long[['request','account','role']])
    mask=long.time<60*DAY
    pd.testing.assert_frame_equal(features(long[mask].reset_index(drop=True)),x.loc[mask,features(long.iloc[:10]).columns].reset_index(drop=True))
    del x
    tests=[sequences(d[keys],'base'),sequences(long[keys],'long')]
    for i in [1,3,5]:
        variant=pd.read_parquet(f'data/development/rate_{i}/transactions.parquet').assign(role='fit')
        tests.append(sequences(pd.concat([long.loc[long.role!='fit',keys],variant]),f'long_{i}'))
    for i in [42,77,202]:
        folder=Path(f'data/pilot/G2_{i}')
        test=pd.read_parquet(folder/'transactions.parquet').merge(pd.read_parquet(folder/'split.parquet')[['request','role']],on='request')
        tests.append(sequences(test,f'pilot_{i}'))
    out=pd.concat(tests)
    save('F8_scan',out)
    print(out[out.matches>0])
    assert not out.loc[(out.signature=='strict')&(out.role!='comparison'),'matches'].sum()
    print('PASS')

if __name__=='__main__': run()
