from data import *
from importlib.metadata import version
from PIL import Image

raw,a,b=load()
t=pd.read_csv(out/'thresholds.csv',float_precision='round_trip')
fixed=t[t.policy=='fixed'].set_index('model')
assert len(t)==330 and t.groupby('model').size().eq(5).all()
assert (t.tp+t.fn==450).all() and (t.fp+t.tn==44550).all()
assert (t.loc[t.policy=='R409','tp']>=409).all()
assert (t.loc[t.policy=='FP1260','fp']<=1260).all()
assert (t.loc[t.policy=='R90','tp']>=405).all()
assert len(pd.read_csv(out/'rebuild.csv'))==354 and pd.read_csv(out/'rebuild.csv').mismatch.sum()==0
assert pd.read_csv(out/'upset.csv').n.sum()==45000
assert (b.night_flag==b.hour.between(1,5)).all()
assert (a.loc[a.target==1,'request_count_7d']==8).all()
assert (b.loc[b.target==1,'request_count_7d']==9).all()
assert (b.request_count_7d<=9).all()
assert (a.request_count_7d<=9).all()
matched=[]
for r in pd.read_csv(v7/'final.csv').query("dataset=='legacy'").itertuples():
    k='V2' if r.name=='saved' else r.name
    h=fixed.loc[k]
    assert h.tp==r.tp and h.fp==r.fp and abs(h.ap-r.ap)<1e-10
    matched.append(k)
assert len(matched)==15
# Restrict to observed terminal requests, after verifying their identity in drift.py.
terminal=b.request_count_7d==9
assert terminal.sum()==4500 and b.loc[terminal,'target'].sum()==450
summary=[]
for k,path in [('V2',v2/spec['path']),('pilot',v7/'ML13_combo.txt'),('full',v7/'ML13_combo_42.txt')]:
    mdl=model(path)
    p=mdl.predict(b[mdl.feature_name()],num_threads=3)
    for part,idx in [('all',b.target.notna()),('terminal',terminal),('nonterminal',~terminal)]:
        y=b.target[idx]
        summary.append(dict(model=k,group=part,n=len(y),positive=y.sum(),fp=sum((p[idx]>=cut)&(y==0)),
            ap=m.average_precision_score(y,p[idx]) if y.sum() else None,
            auc=m.roc_auc_score(y,p[idx]) if y.sum() else None))
save('terminal_scores',summary)
# Check that the training signature in flow ratios changes across periods.
r=[]
for col in ['type_share','activity_ratio_24h_7d','request_count_7d','amount','hour']:
    support=set(a.loc[a.target==1,col].dropna())
    for target in [0,1]:
        d=b.loc[b.target==target,col]
        r.append(dict(feature=col,target=target,n=len(d),missing=d.isna().sum(),seen_in_train_positive=d.isin(support).sum()))
save('support',r)
for f in (home/'figures').glob('*.png'):
    with Image.open(f) as im:
        im.verify()
assert len(list((home/'figures').glob('*.png')))==12
paths=[source,manifest,novel,dl,cfg,v2/spec['path'],v3/'results/model_comparison.csv',
       v3/'results/experiment_history.csv',root/'backup/V1/results/validation_predictions.csv',
       root/'backup/V1/results/model_error_summary.csv',repo/'external-server/src/main/resources/db/init2.sql',
       *[repo/'ai-server/fds'/f for f in ('features.py','legacy.py','personal.py')],
       *[repo/'ai-server/training'/f for f in ('run.py','v3.py','v3_models.py','v4.py','v5.py','v5_phase2.py')],
       *[v3/'models'/f for f in ('EXP-08_xgboost.joblib','EXP-09_catboost.joblib')],
       *sorted(v7.glob('*.txt')),*sorted(v7.parent.glob('*.py')),v7/'final.csv',v7/'scores.csv',v7/'contract.json']
def relative(path):
    return str(path.relative_to(repo) if path.is_relative_to(repo) else path.relative_to(root.parent))
config=dict(files={relative(p):digest(p) for p in paths},
            packages={p:version(p) for p in ['lightgbm','pandas','numpy','scipy','scikit-learn','xgboost',
                           'catboost','matplotlib','pyarrow','joblib','pillow']},
            python=sys.version,cut=cut,seed=42,allowed=['warmup','train','validation'],
            filtered_legacy_digest=hashlib.sha256(
                pd.util.hash_pandas_object(raw,index=True).values.tobytes()).hexdigest())
p=home/'config/inputs.json'
if p.exists():
    assert json.loads(p.read_text(encoding='utf8'))==config,'Input drift'
else:
    p.write_text(json.dumps(config,ensure_ascii=False,indent=2),encoding='utf8')
status={'V8-01':'WARN','V8-02':'WARN','V8-03':'WARN','baseline':'PASS','rebuild':'PASS',
        'V7_final_reproduction':'PASS','five_model_intersection':'PASS','training':False,
        'independent_test_access':False,'scope':'phase 1','next':'V8-04 proposed only'}
(home/'research_status.json').write_text(json.dumps(status,indent=2))
(home/'logs/verification.json').write_text(json.dumps(dict(reproduced=matched,models=len(fixed),
    threshold_rows=len(t),rebuild_checks=354,figures=12,errors=0),indent=2))
held=pd.read_csv(out/'held_thresholds.csv')
assert len(held)==25 and (held.tp+held.fn==101).all() and (held.fp+held.tn==9119).all()
masks=pd.read_csv(out/'upset.csv',dtype={'mask':str})
assert masks.loc[(masks.target==1)&masks['mask'].str.match('1..11'),'n'].sum()==13
assert len(pd.read_csv(out/'pr.csv.gz',usecols=['model']).model.unique())==66
assert len(pd.read_csv(out/'held_pr.csv.gz',usecols=['model']).model.unique())==5
print('PASS',len(matched),len(t),len(held))
