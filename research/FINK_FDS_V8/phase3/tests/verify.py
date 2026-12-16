import sys,json,hashlib
from pathlib import Path
sys.path.insert(0,str(Path.cwd()))
from scripts.load import *
from scripts.quality import raw,features,inputs
from generators.feedback_engine import confirmed_history
from PIL import Image

def digest(file):
    with file.open('rb') as stream:
        return hashlib.file_digest(stream,'sha256').hexdigest()

assert __debug__
for name,h in json.loads(Path('config/main.lock').read_text()).items():
    assert digest(Path(name))==h
for stage in ['pilot','main']:
    for seed in P[stage]['seeds']:
        for k in ['G1','G2']:
            assert json.loads(Path(f'results/{stage}_{seed}_{k}_gate.json').read_text())['passed']
assert json.loads(Path('results/main_82031_chronology_gate.json').read_text())['passed']
d=primary()
assert len(d)==274000 and d.request.is_unique
assert d[d.role.isin(P['roles'])].target.sum()==11400
assert d[d.role=='comparison'].target.sum()==900
assert d[d.role=='comparison'].account.nunique()==5000
assert d[d.env=='unseen_account'].account.nunique()==1000
assert d.loc[d.env=='unseen_account','role'].eq('comparison').all()
assert d.loc[d.scenario.isin(['N8','F5']),'role'].eq('comparison').all()
assert d.loc[d.scenario=='N3','amount'].eq(5000000).all()
assert d.loc[d.role=='comparison','scenario'].nunique()==16
assert d[d.role=='comparison'].groupby('scenario').size().min()>=100
# event maturity check at every transaction using an independent as-of join
for state,field in [('normal','normal_count'),('fraud','fraud_count')]:
    ev=d[d.state==state].sort_values('available')[['account','available']].copy()
    ev['count']=ev.groupby('account').cumcount()+1
    test=pd.merge_asof(d[['account','time',field]].sort_values('time'),ev,left_on='time',
        right_on='available',by='account',allow_exact_matches=False)
    assert test['count'].fillna(0).eq(test[field]).all()
# Independently test that the current amount never affects prior statistics.
z=d[d.account==d.account.value_counts().index[0]].reset_index(drop=True)
z=z.assign(age=(z.time-z.time.min())/DAY)
x=features(z)
j=len(z)//2
z.loc[j:,'amount']+=1111111
xx=features(z)
pd.testing.assert_frame_equal(x.loc[:j].drop(columns='amount'),xx.loc[:j].drop(columns='amount'))
split=d[['account','role','env']].drop_duplicates()
split.groupby(['role','env']).size().to_csv('results/account_split.csv')
# Extra controls, matched k for every diagnostic and a first-row removal indicator.
rows=[]
from scripts.structure import mi
fit=pd.read_parquet('data/development/G1_82031.parquet').query("role=='fit'")
for name,col in dict(short=(fit.length==9),terminal=fit['last'],slot=(fit.account%10==5),
                     periodic=(fit['rank']%10==0),first=(fit.pos==0)).items():
    v=col.astype(int).to_numpy()
    k=min(v.sum(),fit.target.sum())
    r=rng(82031,name,'matched')
    for mode,ix in [('linked',r.choice(np.where(v)[0],k,replace=False)),
                    ('independent',r.choice(len(v),k,replace=False))]:
        rows.append(dict(field=name,mode=mode,n=len(v),k=k,
                    mi=mi(np.bincount(v[ix],minlength=2),np.bincount(v),len(v),k)))
pd.DataFrame(rows).to_csv('results/matched_controls.csv',index=False)
# Versioned schema + null counts for every stored file.
import pyarrow.parquet as pq
catalog=[]
del d
for path in sorted(Path('data').rglob('*.parquet')):
    obj=pq.ParquetFile(path)
    tabs=obj.schema_arrow
    nulls={k:0 for k in tabs.names}
    for batch in obj.iter_batches(batch_size=32768):
        for name,c in zip(tabs.names,batch.columns):
            nulls[name]+=c.null_count
    if path.name=='features.parquet':
        assert set(tabs.names)==set(inputs+['request']+[f'n_{w}m' for w in P['windows_minutes']])
    if path.name=='transactions.parquet':
        assert tabs.names==raw and not sum(nulls.values())
    if path.name=='labels.parquet':
        f=pd.read_parquet(path)
        assert f.state.isin(['normal','fraud']).all() and f.available.is_monotonic_increasing
    if path.name.startswith('G1_'):
        assert sum(nulls.values())==0
    catalog.append(dict(file=path.as_posix(),rows=obj.metadata.num_rows,
                   fields={c.name:str(c.type) for c in tabs},nulls=nulls,sha256=digest(path)))
Path('metadata/schema.json').write_text(json.dumps(catalog,indent=2))
figs=list(Path('figures').glob('*.png'))
for file in figs:
    with Image.open(file) as im: im.verify()
assert len(figs)==20
for path in (Path('data/development')/('rate_'+str(i)) for i in [1,3,5]):
    t=pd.read_parquet(path/'transactions.parquet')
    a=pd.read_parquet(path/'audit.parquet')
    assert len(t)==100000 and t.request.is_unique and t.request.equals(a.request)
    assert a.target.sum()==int(path.name.split('_')[-1])*1000
    assert not a.scenario.isin(['F5','N8']).any()
print('PASS',len(catalog),'parquets,',len(figs),'figures, availability as-of, role and variant checks')
