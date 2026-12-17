from features.compute import *
def matrix(d):
    return pd.concat(compute(d,pd.Series(True,index=d.index)),ignore_index=True).set_index('request')
def test():
    d=load('long')
    d=d[d.account.isin(d.loc[d.role=='fit','account'].unique()[:40])].reset_index(drop=True)
    a=matrix(d)
    before=d.time<75*D
    past=d[before].reset_index(drop=True)
    b=matrix(past)
    pd.testing.assert_frame_equal(a.loc[b.index],b)
    shuffled=d.copy()
    shuffled.loc[shuffled.available.ge(75*D)|shuffled.available.isna(),'state']='normal'
    shuffled.loc[shuffled.available.ge(75*D)|shuffled.available.isna(),'available']=76*D
    shuffled.loc[~before,'amount']+=333333
    c=matrix(shuffled)
    pd.testing.assert_frame_equal(a.loc[b.index],c.loc[b.index])
    j=d.index[d.role=='tune'][0]
    one=d.copy()
    one.loc[j,'amount']+=123456
    f=next(compute(one,one.index==j))
    history=[k for k in a if k.endswith('_center') or (k.endswith('_mean') and 'ratio' not in k) or k.startswith('C__') and not k.endswith('ratio')]
    np.testing.assert_allclose(f[history].values[0],a.loc[d.request[j],history].values,equal_nan=True)
    assert f['M__d90_ratio_mean'].iloc[0]!=a.loc[d.request[j],'M__d90_ratio_mean']
    for r in d[d.role=='tune'].head(80).itertuples():
        q=d[(d.account==r.account)&(d.time<r.time)]
        v=a.loc[r.request]
        assert v.B__prior==len(q)
        assert v.C__confirmed==sum((q.available<r.time)&(q.state=='normal'))
        for w,label in windows.items():
            mask=q.time>=r.time-w*60
            expected=mask.sum() if r.time-q.time.min()>=w*60 else np.nan
            value=v[('B' if label in ['h1','d1'] else 'F')+'__count_'+label]
            np.testing.assert_allclose(value,expected,equal_nan=True)
    # Equal receipt time excluded. Equal transaction times rejected.
    u=d.loc[d.account==d.account.iloc[0]].iloc[:3].reset_index(drop=True)
    u['state']='normal'
    u['available']=u.time[2]
    assert matrix(u).C__confirmed.iloc[-1]==0
    u.loc[0,'available']-=1
    assert matrix(u).C__confirmed.iloc[-1]==1
    u.loc[1,'time']=u.time[0]
    try:matrix(u)
    except AssertionError:pass
    else:raise AssertionError('duplicate timestamp accepted')
    for k,z in [('prefix',b),('changed',c.loc[b.index])]:
        z.to_parquet('tests/'+k+'.parquet')
    return len(b)
if __name__=='__main__':
    n=test()
    print('PASS',n)
    Path('tests/point.json').write_text(json.dumps(dict(rows=n,code=sha(Path('features/compute.py')),contract=sha(Path('config/protocol.md')))))
