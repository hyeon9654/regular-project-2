from recovery import *

def generate(seed):
    r=rng(seed,'F8')
    rows=[]
    for i,mode in enumerate(r.permutation(['reactivation']*100+['recent']*50+['slow']*50)):
        account=seed*1000+i
        t=(125+r.uniform(0,40))*DAY
        history=np.sort(r.uniform(-100,-40,12))*DAY
        if mode=='recent': history[-1]=-r.uniform(1,10)*DAY
        seq=np.r_[history,0,np.cumsum(r.uniform(60,800,2) if mode!='slow' else r.uniform(2200,3600,2))]
        amounts=np.r_[r.integers(10000,300000,12),r.integers(1000,50001,2),r.integers(500000,9000001)]
        for j,offset in enumerate(seq):
            recipient=account*10+(1 if j>=11 else 2)
            rows.append((account*100000+j,account,t+offset,'이체',amounts[j],recipient,
                         'F8' if mode=='reactivation' else mode,'anchor' if j==14 else 'context'))
    return pd.DataFrame(rows,columns=raw+['scenario','role'])

def run():
    verify_source()
    assert not pd.read_csv('results/F8_scan.csv').matches.sum()
    seeds=[83042,83077,83202]
    z=[]
    for seed in seeds:
        d=generate(seed)
        assert d.equals(generate(seed))
        z.append(d)
    d=add_age(pd.concat(z,ignore_index=True))
    assert d.request.is_unique and not d.duplicated(['account','time']).any()
    assert d[raw].notna().all().all() and d.amount.gt(0).all()
    assert set(d.account).isdisjoint(tables('split').account)
    assert set(d.request).isdisjoint(tables('split').request)
    d['target']=d.scenario.eq('F8').astype(int).where(d.role=='anchor')
    counts=sequences(d,'F8')
    assert counts[counts.role=='anchor'].matches.eq(300).all()
    assert counts[counts.role=='context'].matches.eq(0).all()
    for s,g in d.groupby('scenario'):
        strict=sequences(g,s)
        assert strict[strict.role=='anchor'].matches.eq(300 if s=='F8' else 0).all()
    save('F8_check',counts)
    for k,f in dict(transactions=d[raw],audit=d[['request','role','scenario','target']],features=features(d)).items():
        parquet(f'data/F8/{k}.parquet',f)
    print('F8',len(d),d.groupby(['role','scenario']).size())
    print('PASS')
if __name__=='__main__':run()
