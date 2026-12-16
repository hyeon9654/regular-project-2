from generators.g2_generator import *
from scripts.structure import diagnose
from scripts.quality import check,store_group,summaries
import sys
stage=sys.argv[1]
if stage=='main': assert Path('config/main.lock').exists()
for s in P[stage]['seeds']:
    assert json.loads(Path(f'results/{stage}_{s}_G1_gate.json').read_text())['passed']
for seed in P[stage]['seeds']:
    d,pr=generate(stage,seed)
    repeat,pr2=generate(stage,seed)
    assert d.equals(repeat) and pr.equals(pr2)
    del repeat,pr2
    prefix=f'{stage}_{seed}_G2'
    f,x,h=check(d,stage,seed,prefix)
    diagnose(d,stage,seed,'G2')
    info=summaries(d,f,x,h,prefix)
    print(prefix,info)
    pr.to_parquet(f'metadata/{prefix}_profiles.parquet',index=False)
    def write(mask,path):
        store_group(d[mask],f[mask],x[mask],h[mask],Path('data')/path)
    if stage=='pilot':
        write(d.role.notna(),f'pilot/G2_{seed}')
    else:
        assert set(d.scenario)>=set(['N'+str(i) for i in range(1,10)]+['F'+str(i) for i in range(1,8)])
        assert info['special'] and d.target[d.phase=='during'].sum()
        write(d.role=='warmup','warmup')
        write(d.role.isin(['calibration','comparison']),'validation')
        write(d.role.isin(['fit','tune','update']),'development/base')
        for rate in P['fit_variants']:
            name='rate_'+str(round(rate*100))
            alt,_=generate(stage,seed,rate)
            assert alt.equals(generate(stage,seed,rate)[0])
            m=alt.role=='fit'
            assert alt.target[m].sum()==round(rate*m.sum())
            assert set(alt.request[m])==set(d.request[d.role=='fit'])
            assert alt[alt.role=='warmup'].reset_index(drop=True).equals(d[d.role=='warmup'].reset_index(drop=True))
            af,ax,ah=check(alt,stage,seed,name)
            store_group(alt[m],af[m],ax[m],ah[m],Path('data/development')/name)
            assert f[~m].reset_index(drop=True).equals(af[~m].reset_index(drop=True))
            print(name,len(alt[m]),alt.target[m].sum())
    Path('results/'+prefix+'_checks.json').write_text(json.dumps(info))
