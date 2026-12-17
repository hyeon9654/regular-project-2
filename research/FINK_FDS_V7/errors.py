from common import *
import io,zipfile,json,joblib
from sklearn.metrics import average_precision_score

check(source)
b=read('validation')
v3=root/'FINK_FDS_V3'
history=pd.read_csv(v3/'results/experiment_history.csv',index_col=0)
refs=pd.read_csv(v3/'results/model_comparison.csv',index_col=0)
alerts={'V2':score(lgb.Booster(model_file=str(v2/spec['path'])),b)[0]>=cut}
for key in ['EXP-08_xgboost','EXP-09_catboost']:
    x=b[json.loads(history.loc[key,'features'])].copy()
    x['request_type']=x.request_type.cat.codes
    model=joblib.load(v3/'models'/(key+'.joblib'))
    p=model.predict_proba(x)[:,1]
    ref=refs.loc[key]
    assert abs(average_precision_score(b.target,p)-ref.ap)<1e-7
    alerts[key]=p>=ref.threshold
    assert sum(alerts[key] & (b.target==0))==ref.fp
z=zipfile.ZipFile(root.parent/'Downloads/FINK_FT_V1_DL46_Backup_20261211_233952.zip')
d=pd.read_parquet(io.BytesIO(z.read('data/dl46_error_df.parquet')))
print(d.request_type.unique(),len(d))
legacy=pd.read_parquet(root/'backup/V1/data/fds_prepared.parquet',filters=[('split','=','validation')])
legacy.index=legacy.request_id.astype(str)
legacy=legacy.loc[b.index]
assert not legacy.duplicated(base[:17]+['target']).any()
for col in base[:17]+['target']:
    np.testing.assert_array_equal(legacy[col].to_numpy(),d[col].to_numpy())
for key in ['mlp','ft']:
    alerts[key]=d[key+'_prediction'].to_numpy().astype(bool)
b['amount_bin']=pd.cut(b.amount,[-np.inf,100000,1000000,5000000,np.inf])
b['account']=accounts(b)
for label,keys in [('trees',list(alerts)[:3]),('dl',['mlp','ft']),('five',list(alerts))]:
    flags=np.vstack([alerts[k] for k in keys])
    b[label+'_fn']=(b.target==1)&~flags.any(axis=0)
    b[label+'_fp']=(b.target==0)&flags.all(axis=0)
print(b.iloc[:,-6:].sum())
for key in ['request_type','amount_bin','hour','account']:
    t=b.groupby(key,observed=True)[list(b.columns[-6:])].sum()
    if key=='account':
        t=t.value_counts().rename('accounts').reset_index()
    t.to_csv(out/('intersection_'+key+'.csv'))
