from generators.g1_generator import *
from scripts.structure import diagnose,controls
import sys
stage=sys.argv[1]
if stage=='main': assert Path('config/main.lock').exists()
for seed in P[stage]['seeds']:
    d=generate(stage,seed)
    assert d.equals(generate(stage,seed))
    assert d.request.is_unique and d.amount.gt(0).all() and d.notna().all().all()
    assert not d.duplicated(['account','time','kind','amount','recipient']).any()
    assert set(d[d.role=='comparison'].account)-set(d[d.role=='fit'].account)
    dest='pilot' if stage=='pilot' else 'development'
    d.to_parquet(f'data/{dest}/G1_{seed}.parquet',index=False)
    controls(d,seed)
    diagnose(d,stage,seed,'G1')
