from evaluation import *
import pyarrow.parquet as pq
import gc
guard=json.loads(Path('tests/point.json').read_text())
assert __debug__ and guard['code']==sha(Path('features/compute.py')) and guard['contract']==sha(Path('config/protocol.md'))
groups={}
for k in pq.ParquetFile(path('long')).schema_arrow.names:
    if k!='request':groups.setdefault(k.split('__')[0],[]).append(k)
assert set(groups)==set('B M H F R L T C V7 missing population blend A0 A1 A2 A3 A4_7 A4_14 A4_30 A4_60 A4_90 A5 A6 defined normalMean clip'.split())
Path('config/columns.json').write_text(json.dumps(groups,indent=2))
profiles=[g for g in groups if g.startswith('A') or g in ['defined','normalMean','clip']]
experiments={'B0':[],**dict(zip(['B'+str(i) for i in range(1,7)],[[k] for k in 'MHFRLC'])),
    **{g:[g] for g in profiles+['V7','missing','population','blend']},'typed':['T'],'amount_type':['M','T']}
for br in ['base','g1','old','recent','thin']:
    experiments[br]=[]
experiments['base_amount']=['M']
experiments['base_profile']=['A2']
rows=[];checks=[];times=[];lookup={}
def run(name,extra):
    branch='base' if name.startswith('base') else name if name in ['g1','thin','old','recent'] else 'long'
    cols=sum([groups[g] for g in ['B']+extra],[])
    d=meta(branch)
    assert d.request.is_unique
    train=d.role.eq('fit')
    val=d.role.eq('tune')
    x=pd.read_parquet(path(branch),columns=['request']+cols,use_threads=False)
    assert np.array_equal(d.request,x.pop('request'))
    xx=x[train]
    tt=x[val]
    dy=d[val]
    y=d.target[train].astype(int)
    assert y.sum()==10000 and len(y)==100000 and dy.target.sum()==200
    del x
    for seed in SEEDS:
        label=name+'_'+str(seed)
        start=time.perf_counter()
        mdl=lgb.LGBMClassifier(**dict(S['parameters'],random_state=seed,n_jobs=2))
        mdl.fit(xx,y,categorical_feature=['B__kind'])
        v=mdl.booster_
        elapsed=time.perf_counter()-start
        fp=Path('models/'+label+'.txt')
        fp.write_bytes(v.model_to_string().encode())
        start=time.perf_counter()
        p=predict(v,tt)
        duration=time.perf_counter()-start
        np.testing.assert_allclose(p,predict(readmodel(label),tt),rtol=0,atol=1e-12)
        if branch=='long':
            left,right=[pd.read_parquet('tests/'+key+'.parquet',columns=cols) for key in ['prefix','changed']]
            np.testing.assert_array_equal(predict(v,left),predict(v,right))
        np.save('models/'+label+'_tune.npy',p)
        result=assess(dy,p,CUT)
        rows.append(dict(name=name,seed=seed,branch=branch,features=len(cols),train_sec=elapsed,
            predict_us=duration*1e6/len(p),bytes=fp.stat().st_size,**result))
        lookup[label]=dict(columns=cols,branch=branch,model_sha=sha(fp))
        del v,mdl
    save('tune',rows)
    print(name,pd.DataFrame(rows[-3:])[['ap','matched_fp']].mean().round(5).to_dict())
    gc.collect()

for k,extra in experiments.items():run(k,extra)
df=pd.DataFrame(rows).groupby('name')[['ap','matched_fp','features']].mean()
tab=df.loc[['B'+str(i) for i in range(1,7)]].sort_values(['ap','matched_fp','features'],ascending=[False,True,True])
good=tab[(tab.ap>df.at['B0','ap'])&(tab.matched_fp<=df.at['B0','matched_fp'])]
chosen=list(good.index if len(good)>=2 else tab.index[:2])
combo=sum([experiments[k] for k in chosen],[])
run('B7',combo)
for k in chosen:
    run('drop_'+k,[j for j in combo if j not in experiments[k]])
# Preserve the comparative effect of all six groups even when B7 has only two.
run('full',list('MHFRLC'))
for j in 'MHFRLC':
    run('minus_'+j,[g for g in 'MHFRLC' if g!=j])
df=pd.DataFrame(rows).groupby('name')[['ap','matched_fp','features']].mean()
def pick(names):
    tab=df.loc[names].sort_values(['ap','matched_fp','features'],ascending=[False,True,True])
    ok=tab[tab.matched_fp<=df.at['B0','matched_fp']]
    return (ok if len(ok) else tab).index[0]
choice=dict(eligible=list(good.index),B7=chosen,personal=pick(['B'+str(i) for i in range(1,8)]),
    profile=pick([g for g in profiles if g.startswith('A')]),models=lookup)
Path('config/selection.json').write_text(json.dumps(choice,indent=2))
print(chosen,choice['personal'],choice['profile'])
