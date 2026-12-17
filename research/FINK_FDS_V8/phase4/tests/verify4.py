import sys
from pathlib import Path
sys.path.insert(0,str(Path.cwd()))
from common import *
a,b=[pd.read_parquet('data/'+k+'_keys.parquet') for k in ['base','long']]
assert b.target.isin([0,1]).all()
b['target']=b.target.astype('int8')
pd.testing.assert_frame_equal(a[['request','target','role']],b[['request','target','role']])
allowed=set(json.loads(Path('config/model_inputs.json').read_text())['allow'])
for k,m in json.loads(Path('config/selection.json').read_text())['models'].items():
    assert set(m['columns'])<=allowed and 'request' not in m['columns']
for log in Path('logs').glob('*.json'):
    if log.name.startswith('font'):continue
    info=json.loads(log.read_text())
    if 'key_hash' in info:
        assert sha(path(info['branch']))==info['sha']
        assert sha(path(info['branch']+'_keys'))==info['key_hash']
base=load('base')
long=load('long')
extra=long[~long.request.isin(base.request)]
rows=[]
for name,g in [('base_warmup',base[base.role=='warmup']),('extra',extra),('fit',base[base.role=='fit'])]:
    rows.append(dict(group=name,n=len(g),accounts=g.account.nunique(),mean=g.amount.mean(),median=g.amount.median(),p95=g.amount.quantile(.95),night=(g.time%D//3600).between(1,5).mean()))
assert len(extra)==168810
print(pd.DataFrame(rows).to_string(index=False))
save('source_shift',rows)
print('PASS')
