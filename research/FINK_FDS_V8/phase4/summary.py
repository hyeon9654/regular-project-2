from external import *
import pyarrow.parquet as pq
# Check saved artifacts. No new model fit.
def r(key):return pd.read_csv('results/'+key+'.csv')
def compare(df,keys,name):
    out=df.groupby(keys)[['ap','pr_auc','roc','ap1','tp','fn','fp','tn','fpr','recall','precision','f1','matched_fp','matched_recall','budget_recall','high_fpr','small_recall','repeat_accounts']].agg(['mean','std','min','max'])
    out.columns=['_'.join(k) for k in out.columns]
    save(name,out.reset_index())
compare(r('tune'),['name'],'tune_seeds')
compare(r('pilot'),['name','policy'],'pilot_seeds')
for key in ['tune','pilot','stress','segments','calibration']:
    v=r(key)
    assert (v.tp+v.fn+v.fp+v.tn==v.n).all()
assert len(r('tune'))==141
assert len(r('calibration'))==129*3
assert len(r('pilot'))==120*3
assert r('identical').ap.eq(.5).all()
np.testing.assert_allclose(r('identical').roc,.5,rtol=0,atol=1e-14)
assert len(r('bootstrap'))==40
assert r('perturbation').query('method=="A5"').changed.sum()==0
d,x=combined()
# No duplicates of main split IDs within pilot key space.
assert set(d.request).isdisjoint(set(meta('long').request))
assert set(meta('long').role)=={'fit','tune','calibration'}
assert (d.role=='comparison').all()
keys=['B0','B2','B7','A2','A5','A6','A4_90']
scores=pd.read_parquet('data/pilot_scores.parquet')
stats=[]
for key in keys:
    for seed in SEEDS:
        label=key+'_'+str(seed)
        v=readmodel(label)
        p=scores[label].values
        np.testing.assert_array_equal(p,predict(v,x))
        t=frozen['cuts'][label]['recall']
        for g,ix in d.groupby('source').indices.items():
            stats.append(dict(name=key,model_seed=seed,source=g,**assess(d.iloc[ix],p[ix],t)))
save('cross_seeds',stats)
prior=meta('long')
dist=[]
for name in ['base','long',*branches]:
    d=meta(name)
    x=pd.read_parquet(path(name),columns=['B__prior','H__distance','M__d180_ratio_mean','M__d90_ratio_med','R__share'])
    for role,ix in d.groupby('role').indices.items():
        for k in x:
            z=x[k].values[ix]
            dist.append(dict(branch=name,role=role,n=len(ix),feature=k,missing=np.isnan(z).mean(),
                median=np.nanmedian(z) if np.isfinite(z).any() else np.nan))
save('availability',dist)
print('PASS',len(stats))
