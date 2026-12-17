from external import *
from features.compute import compute
import pyarrow.parquet as pq
# Reconcile role IDs and feature clocks, emit a shared DL preprocessing contract.
files={}
for f in sorted(Path('data').glob('*.parquet')):
    s=pq.ParquetFile(f)
    files[f.name]=dict(rows=s.metadata.num_rows,sha=sha(f),types={k.name:str(k.type) for k in s.schema_arrow})
for b in ['base','long','thin','recent','old','g1','pilot42','pilot77','pilot202','stress','F8']:
    z=meta(b)
    if b in ['base','long','thin','recent','old','g1']:assert not z.role.isin(['comparison','update']).any()
    v=json.loads(Path('logs/'+b+'.json').read_text())
    assert v['sha']==files[b+'.parquet']['sha'] and v['key_hash']==files[b+'_keys.parquet']['sha']
    assert z.request.is_unique
columns=json.loads(Path('config/columns.json').read_text())
allcols=sum(columns.values(),[])
assert len(set(allcols))==len(allcols)
blocked=['request','account','recipient','target','scenario','drift','change_at','phase','env','time','state','available','appealed','role','step','rank','position','profile_truth','seed','branch','case_id']
assert not set(blocked)&set(allcols)
for name,desc in choice['models'].items():
    assert desc['model_sha']==sha(Path('models/'+name+'.txt'))
    assert readmodel(name).feature_name()==desc['columns']
    assert set(desc['columns'])<=set(allcols)
    assert len(np.load('models/'+name+'_tune.npy'))==20000
Path('config/dataset.json').write_text(json.dumps(files,indent=2))
Path('config/model_inputs.json').write_text(json.dumps(dict(allow=allcols,forbid=blocked,
    deny_unknown=True,kind=TYPES,default='float32',null='NaN',keys='request'),ensure_ascii=False,indent=2),encoding='utf8')
d=meta('long')
assert np.array_equal(meta('base').request,d.request)
assert d.groupby('role').target.sum().to_dict()=={'fit':10000,'tune':200,'calibration':300}
d[['request','role']].to_parquet('data/splits.parquet',index=False)
normalization={}
for key,cols in columns.items():
    x=pd.read_parquet(path('long'),columns=cols,use_threads=False)
    tr=x.loc[d.role=='fit'].astype('float64')
    for c in cols:
        q=tr[c].dropna()
        normalization[c]=dict(n=len(q),median=float(q.median()) if len(q) else None,
            mean=float(q.mean()) if len(q) else None,sd=float(q.std(ddof=0)) if len(q) else None)
Path('config/dl_fit.json').write_text(json.dumps(normalization,indent=2))
importance=[]
for label in ['B0','B1','B2','B7','A5','A6']:
    for seed in SEEDS:
        v=readmodel(f'{label}_{seed}')
        for col,gain in zip(v.feature_name(),v.feature_importance('gain')):
            importance.append(dict(name=label,seed=seed,feature=col,gain=gain))
save('importance',importance)
# Causal stability under perturbing all unconfirmed/disputed past amounts on a diagnostic copy.
records=[]
for br in branches:
    z=load(br)
    ix=targets(z,br)
    initial=pd.read_parquet(path(br))
    for condition,mask in [('pending_fraud',(z.target==1)&z.state.eq('pending')),('disputed',z.state.eq('disputed'))]:
        alt=z.copy()
        alt.loc[mask,'amount']*=5
        comp=pd.concat(compute(alt,ix,brief=True),ignore_index=True)
        for method in ['A1','A2','A5','A6','clip']:
            k=method+'__center'
            delta=abs(comp[k]-initial[k])
            assert initial[k].isna().equals(comp[k].isna())
            if method=='A5':assert not delta.gt(0).any()
            records.append(dict(source=br,condition=condition,method=method,input_rows=mask.sum(),
                changed=delta.gt(0).sum(),max_delta=delta.max(),avg_delta=delta.mean()))
save('perturbation',records)
# Prehistory has no labels. Compare profile tracking only.
e=pd.read_parquet(P/'long/prehistory.parquet')
e=e.sort_values(['account','time'])
aa=pd.read_parquet(P/'long/trajectory_audit.parquet').set_index('request')
pr=pd.read_parquet('../phase3/metadata/main_82031_G2_profiles.parquet').set_index('account')
e['available']=np.nan;e['state']='pending';e['role']='extended'
s=e.account.drop_duplicates().iloc[:500]
e=e.loc[e.account.isin(s)].reset_index(drop=True)
x=pd.concat(compute(e,np.ones(len(e),bool),brief=True),ignore_index=True)
e['scale']=e.request.map(aa.initial_scale)
e['stage']=np.select([e.time<-210*D,e.time<-60*D],['before','transition'],default='last30')
e['base']=e.account.map(pr.base)
records=[]
for name in ['A0','A1','A2','A3','A4_90','A5','A6']:
    e['relative_center']=x[name+'__center']/e.base
    for (level,period),sub in e.groupby(['scale','stage']):
        records.append(dict(name=name,initial=level,period=period,rows=len(sub),usable=sub.relative_center.count(),
            median_relative=sub.relative_center.median()))
save('long_drift',records)
print('PASS',len(allcols),len(choice['models']),len(files))
