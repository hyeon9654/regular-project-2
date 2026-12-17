from external import *
from features.compute import windows
from scipy.stats import ks_2samp
from sklearn.metrics import mutual_info_score
history=[];shift=[];controls=[];meta_info={}
for branch in ['base','long']:
    d=load(branch)
    ix=targets(d,branch)
    z=meta(branch)
    np.testing.assert_array_equal(z.request,d.request[ix])
    cols=['request','B__amount','B__mean','B__prior','H__hour','H__strength','H__habitual','M__d30_pct','R__new']
    x=pd.read_parquet(path(branch),columns=cols)
    age=(d.time-d.groupby('account').time.transform('min'))/D
    v=pd.factorize(d.account)[0]*D*500+d.time.to_numpy()
    for w,tag in windows.items():
        c=(np.arange(len(v))-np.searchsorted(v,v-w*60))[ix]
        covered=age[ix].values*D>=w*60
        levels=pd.cut(c,[-1,0,4,9,19,np.inf],labels=['0','1-4','5-9','10-19','20+'])
        for role in ['fit','tune','calibration']:
            msk=z.role.eq(role).values
            for lev in levels.categories:
                m=msk&(levels==lev)
                history.append(dict(branch=branch,role=role,window=tag,bin=lev,n=sum(m),covered=sum(m&covered),partial=sum(m&~covered)))
            yy=z.target[msk].values
            u=c[msk]
            shift.append(dict(branch=branch,role=role,window=tag,unique_pos=len(np.unique(u[yy==1])),
                mi_bins=mutual_info_score(yy,levels[msk]),ks=ks_2samp(u[yy==1],u[yy==0]).statistic))
    if branch=='long':
        z=z[z.role=='tune']
        x=x.loc[z.index]
        x.assign(account=z.account,target=z.target).to_parquet('data/tune_summary.parquet')
save('history',history);save('frequency_audit',shift)
# Conditional duration / sample-size / composition probes. Only observed, earlier rows.
d=load('long')
e=d[d.role=='extended']
base=d[d.role!='extended']
test=meta('long')
tune=test[test.role=='tune']
v=readmodel('B0_42')
a=pd.read_parquet(path('long'),columns=v.feature_name()).loc[tune.index]
ts=frozen['cuts']['B0_42']['recall']
old=e[e.time<-180*D]
new=e[e.time>=-90*D]
k=pd.concat([old.groupby('account').size(),new.groupby('account').size()],axis=1).min(axis=1,skipna=False).fillna(0)
for name,prior in [('base',e.iloc[:0]),('old_equal',old[old.groupby('account').cumcount()<old.account.map(k)]),
                   ('recent_equal',new[new.groupby('account').cumcount()<new.account.map(k)]),('full',e)]:
    h=pd.concat([prior,base]).sort_values(['account','time'])
    g=h.groupby('account')
    h['prior']=g.cumcount()
    h['mean']=(g.amount.cumsum()-h.amount)/h.prior.replace(0,np.nan)
    h['rc']=h.groupby(['account','recipient']).cumcount().where(h.recipient>=0)
    r=h.set_index('request').loc[tune.request]
    for mode in ['all','mean_only','count_only']:
        zz=a.copy()
        if mode!='count_only':zz['B__mean']=r['mean'].values.astype('float32')
        if mode!='mean_only':
            zz['B__prior']=r.prior.values
            zz['B__recipient']=r.rc.values
        score=predict(v,zz)
        controls.append(dict(prior=name,prior_n=len(prior),mode=mode,**assess(tune,score,ts)))
save('history_controls',controls)
# Evaluation-only diagnosis. Never feed aggregate labels back into feature construction.
m,x=combined()
t=pd.read_parquet('data/pilot_scores.parquet')
assert np.array_equal(m.request,t.request)
groups=[];summary=[]
m['reliability']=pd.cut(x.H__strength,[-1,.25,.5,.75,1.001]).astype(str)
m['era']=np.where(m.drift=='stable','stable',m.drift+'_'+m.phase)
m['established']=np.where(m.env=='unseen_account','new','seen')
m['first']=np.where(x.B__prior==0,'zero',np.where(x.B__prior<5,'1-4','5+'))
for name in main:
    label=name+'_42'
    p=t[label].values
    cut=frozen['cuts'][label]['recall']
    for field in ['reliability','first','established','era']:
        grouped(m,p,cut,field,groups,name)
    for field in ['scenario','env']:
        for val,idx in m.groupby(field).indices.items():
            y=m.target.values[idx].astype(int)
            summary.append(dict(name=name,field=field,value=val,**measure(y,p[idx],cut),**rank(y,p[idx])))
save('additional',groups)
save('environments',summary)
# Stored profile payload, excluding identifiers, using uncompressed float32 snapshots.
records=[]
for name,s in choice['models'].items():
    if name.endswith('_42'):
        records.append(dict(name=name[:-3],count=len(s['columns']),bytes_per_snapshot=4*len(s['columns'])))
save('payload',records)
print('PASS',len(history),len(controls),len(groups))
