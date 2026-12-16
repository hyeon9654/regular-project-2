from evaluation import *
choice=json.loads(Path('config/selection.json').read_text())
thresholds={}
rows=[]
for br in ['long','base']:
    d=meta(br)
    msk=d.role=='calibration'
    keys=d[msk]
    assert len(keys)==30000 and keys.target.sum()==300
    x=pd.read_parquet(path(br),use_threads=False)[msk]
    for label,spec in choice['models'].items():
        if spec['branch']!=br:continue
        assert spec['model_sha']==sha(Path('models')/(label+'.txt'))
        mdl=readmodel(label)
        p=predict(mdl,x)
        c=cuts(keys.target.to_numpy(int),p)
        thresholds[label]=c
        for policy,t in c.items():
            rows.append(dict(model=label,policy=policy,**measure(keys.target.to_numpy(),p,t)))
    del x
save('calibration',rows)
contract=dict(cuts=thresholds,selection=sha(Path('config/selection.json')),protocol=sha(Path('config/protocol.md')))
Path('config/frozen.json').write_text(json.dumps(contract,indent=2))
print('frozen',len(thresholds))
