from recovery import *
from scripts.quality import inputs
from PIL import Image
import pyarrow.parquet as pq

verify_source()
assert json.loads(Path("results/main_82031_chronology_gate.json").read_text())["passed"]
seen=set()
for folder in ['data/warmup','data/development/base','data/validation','data/long','data/stress','data/F8']:
    path=Path(folder)
    t=pd.read_parquet(path/('prehistory.parquet' if path.name=='long' else 'transactions.parquet'))
    assert t.request.is_unique and not seen.intersection(t.request)
    seen.update(t.request)
    assert not t.duplicated(['account','time','kind','amount','recipient']).any()
    assert (t.time.notna()&t.amount.gt(0)).all()
d=primary()
assert d.request.is_unique and not d.duplicated(['account','time']).any()
for i,role in enumerate(P['roles']):
    g=d[d.role==role]
    assert g.time.between(P['days'][i]*DAY,P['days'][i+1]*DAY,inclusive='left').all()
    assert len(g)==P['main']['n'][i] and g.target.sum()==round(len(g)*P['positive'][i])
assert d[d.env=='unseen_account'].role.eq('comparison').all()
assert set(d.account[d.role=='update']).isdisjoint(d.account[d.role!='update'])
assert d[d.scenario.isin(['F5','N8'])].role.eq('comparison').all()
assert d[d.scenario=='F5'].target.sum()==144
assert d[d.scenario=='N2'].groupby('account').size().eq(1).all()
stable=d[d.drift=='growth']
assert stable[stable.phase=='after'].amount.median()>stable[stable.phase=='before'].amount.median()
assert d.loc[(d.state=='pending')|(d.state=='disputed'),'available'].isna().all()
ev=d[d.available.notna()]
assert (ev.time<ev.selected).all() and (ev.selected<ev.reviewed).all()
assert (ev.reviewed<ev.confirmed).all() and (ev.confirmed<ev.available).all()
assert (ev.target==ev.state.eq('fraud')).all()
# Cross-check every 90d and 180d rolling mean using independent cumulative sums.
hist=pd.read_parquet('data/long/prehistory.parquet')
g=add_age(pd.concat([hist,d[raw]],ignore_index=True))
x=pd.read_parquet('data/long/features.parquet')
assert x.request.equals(g.request)
assert set(x.columns)==set(inputs+['request']+[f'n_{w}m' for w in P['windows_minutes']]+[f'mean_{w}d' for w in [7,30,90,180,365]])
v=g.time.to_numpy()+g.account.to_numpy()*500*DAY
assert np.all(np.diff(v)>0)
cs=np.r_[0,g.amount.cumsum().values]
for w in [7,30,90,180,365]:
    j=np.searchsorted(v,v-w*DAY)
    n=np.arange(len(v))-j
    ref=np.where((g.age>=w)&(n>=5),(cs[:-1]-cs[j])/np.maximum(1,n),np.nan)
    np.testing.assert_allclose(x[f'mean_{w}d'],ref,rtol=1e-10,equal_nan=True)
    np.testing.assert_allclose(x[f'n_{w*1440}m'],np.where(g.age>=w,n,np.nan),equal_nan=True)
# Membership reconstruction of the old pre-evaluation signature, distinct from F8.
q=d.role.isin(['fit','tune','calibration','update'])
near=(d.amount>=15000000)&d.hour.between(0,6)&d.recipient_prior.eq(0)
med=d.groupby('account').amount.transform(lambda s:s.expanding().median().shift())
assert sum(q&near)==20 and sum(q&near&(d.amount>=15*med))==0
assert sum((d.role=='warmup')&near)==2
assert pd.read_csv('results/F8_scan.csv').matches.sum()==0
# Validate 3 rare generators and both class definitions, no re-creation of original pilots.
import rare
f=pd.read_parquet('data/F8/transactions.parquet')
for seed in [83042,83077,83202]:
    block=f[f.account//1000==seed].reset_index(drop=True)
    pd.testing.assert_frame_equal(block,rare.generate(seed)[raw])
    assert block.account.nunique()==200
for path in Path('figures').glob('*.png'):
    with Image.open(path) as image: image.verify()
info=[]
for path in sorted(Path('data').rglob('*.parquet')):
    file=pq.ParquetFile(path)
    info.append(dict(path=path.as_posix(),rows=file.metadata.num_rows,
           schema=str(file.schema_arrow.remove_metadata()),sha256=sha(path)))
save('verified_files',pd.DataFrame(info))
print('PASS',len(info),'data files',len(seen),'unique requests across base and supplements',len(x),'long feature rows')
