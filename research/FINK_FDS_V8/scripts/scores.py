from data import *
import io, zipfile, joblib
from itertools import product

raw,a,b=load()
y=b.target.to_numpy()
pilot=a[a.created_at>=a.created_at.sort_values().iloc[168000]]
pred,thresholds,perf,curves={}, {}, [], []
ref=pd.read_csv(v3/'results/model_comparison.csv',index_col=0)
hist=pd.read_csv(v3/'results/experiment_history.csv',index_col=0)


def register(name,p,t,ap,tp,fp):
    p=np.asarray(p)
    assert abs(m.average_precision_score(y,p)-ap)<1e-7,name
    assert ((p>=t)&(y==1)).sum()==tp and ((p>=t)&(y==0)).sum()==fp,name
    pred[name]=p
    thresholds[name]=t


def compare(name,p,t):
    precision, recall, thr=m.precision_recall_curve(y,p)
    f1=2*precision*recall/(precision+recall+1e-18)
    ap=m.average_precision_score(y,p)
    auc=m.roc_auc_score(y,p)
    curves.append(pd.DataFrame(dict(model=name,precision=precision,recall=recall,threshold=np.r_[thr,np.nan])))
    idx=np.searchsorted(np.sort(p[y==0]),thr)
    # Smallest feasible cutoff maximizes recall under a hard FP budget.
    for policy,c in [('fixed',t),('R90',np.sort(p[y==1])[-405]),('R409',np.sort(p[y==1])[-409]),
                     ('FP1260',thr[idx>=43290][0]),('best_F1',thr[np.argmax(f1)])]:
        tn,fp,fn,tp=m.confusion_matrix(y,p>=c).ravel()
        perf.append(dict(model=name,policy=policy,cut=c,tp=tp,fp=fp,fn=fn,tn=tn,
            precision=tp/(tp+fp) if tp+fp else np.nan,recall=tp/450,fpr=fp/44550,
            f1=2*tp/(2*tp+fp+fn),ap=ap,roc_auc=auc))


v=model(v2/spec['path'])
assert v.feature_name()==base
def predict(v,d):
    return v.predict(d[v.feature_name()],num_threads=3)


register('V2',predict(v,b),cut,.29151295638986163,409,1260)
assert abs(m.roc_auc_score(y,pred['V2'])-.9852297293926924)<1e-10
n=pd.read_parquet(novel,filters=[('split','=','validation')])
npred=predict(v,n)
assert len(n)==22215 and n.target.sum()==519 and (npred[n.target==1]>=cut).sum()==22
save('novel',[dict(n=len(n),positive=n.target.sum(),tp=22,fp=sum(npred[n.target==0]>=cut),
                   recall=22/519,ap=m.average_precision_score(n.target,npred))])
for tag,key in [('X3','EXP-08_xgboost'),('C3','EXP-09_catboost')]:
    x=b[json.loads(hist.loc[key,'features'])].copy()
    x['request_type']=x.request_type.cat.codes
    p=joblib.load(v3/'models'/(key+'.joblib')).predict_proba(x)[:,1]
    r=ref.loc[key]
    register(tag,p,r.threshold,r.ap,r.tp,r.fp)

old=root/'backup/V1/results'
oldp=pd.read_csv(old/'validation_predictions.csv',dtype={'request_id':str},index_col=0,float_precision='round_trip')
assert oldp.index.is_unique and len(oldp)==len(b)
oldp=oldp.loc[b.index]
np.testing.assert_array_equal(oldp.target,y)
for tag,(key,r) in zip(['V1','X1','C1'],pd.read_csv(old/'model_error_summary.csv',index_col=0,float_precision='round_trip').iterrows()):
    register(tag,oldp[key].astype('float32' if tag=='X1' else 'float64'),r.Threshold,r.AP,r.TP,r.FP)
with zipfile.ZipFile(dl) as z:
    d=pd.read_parquet(io.BytesIO(z.read('data/dl46_error_df.parquet')))
    table=pd.read_csv(z.open('results/DL45_model_comparison.csv'),index_col='Model',float_precision='round_trip')
    prior=raw.loc[b.index]
    assert not prior.duplicated(base[:17]+['target']).any()
    for k in base[:17]+['target']:
        np.testing.assert_array_equal(prior[k],d[k])
    for tag,key in [('mlp','Optimized MLP'),('ft','FT-Transformer V1')]:
        r=table.loc[key]
        register(tag,d[tag+'_probability'],r.Threshold,r.AP,r.TP,r.FP)
        np.testing.assert_array_equal(pred[tag]>=thresholds[tag],d[tag+'_prediction'])
for k,p in pred.items():
    compare(k,p,thresholds[k])

gap=[]
for name,frame in [('pilot',pilot),('full',a)]:
    mdl=model(v7/('ML13_combo'+('_42' if name=='full' else '')+'.txt'))
    save('gain_'+name,dict(feature=mdl.feature_name(),gain=mdl.feature_importance('gain')))
    for split,d in [('validation',b)]+([('internal',pilot)] if name=='pilot' else []):
        p=predict(mdl,d)
        prevalence=d.target.mean()
        sample_w=np.where(d.target==1,.01/prevalence,.99/(1-prevalence))
        gap.append(dict(model=name,split=split,n=len(d),rate=prevalence,
            ap=m.average_precision_score(d.target,p),ap_at_1pct=m.average_precision_score(d.target,p,sample_weight=sample_w),
            auc=m.roc_auc_score(d.target,p),pos_median=np.median(p[d.target==1]),neg_median=np.median(p[d.target==0])))
save('gap',gap)
for file,ds in [('scores','internal'),('final','legacy')]:
    r=pd.read_csv(v7/(file+'.csv'))
    row=r[(r.dataset==ds)&(r.name==('ML13_combo' if ds=='internal' else 'ML13_combo_42'))].iloc[0]
    assert abs(row.ap-gap[1 if ds=='internal' else 2]['ap'])<1e-10
for file in sorted(v7.glob('*.txt')):
    if file.stem.endswith('_613') or file.stem=='ML01_refit':
        continue
    mdl=model(file)
    x=b.copy()
    x['minute']=x.created_at.dt.minute
    x['band']=x.hour//3
    x['type_hour']=x.request_type.cat.codes.astype(int)*24+x.hour
    x['week_hour']=x.created_at.dt.weekday*24+x.hour
    x['constant']=0
    compare(file.stem,predict(mdl,x),cut)
save('thresholds',perf)
pd.concat(curves).to_csv(out/'pr.csv.gz',compression='gzip',index=False)
flags={k:p>=thresholds[k] for k,p in pred.items()}
combos=[]
for keys in product(['V1','V2'],['X1','X3'],['C1','C3']):
    u=np.stack([flags[k] for k in (*keys,'mlp','ft')])
    fp=u.all(axis=0)&(y==0)
    combos.append(dict(models='+'.join(keys),fp=fp.sum(),over_1m=sum(fp&(b.amount>1e6)),fn=sum(~u.any(axis=0)&(y==1))))
save('versions',combos)
print(combos,gap)

keys=['V2','X3','C3','mlp','ft']
errors=pd.DataFrame({k:(flags[k]!=y) for k in keys},index=b.index)
masks=errors.astype(int).astype(str).agg(''.join,axis=1)
save('upset',pd.DataFrame(dict(mask=masks,target=y)).value_counts().rename('n').reset_index())
errors['five']=errors.all(axis=1)
errors['dl']=errors.mlp&errors.ft
errors['trees']=errors[keys[:3]].all(axis=1)
assert errors.loc[y==0,'five'].sum()==975 and errors.loc[(y==0)&(b.amount>1e6),'five'].sum()==549
assert errors.loc[y==1,'dl'].sum()==41
b['amount_bin']=pd.cut(b.amount,[-np.inf,100000,500000,1000000,5000000,np.inf],labels=['<=100k','100-500k','500k-1M','1-5M','>5M'])
b['high']=b.amount>1e6
b['joint']=b.request_type.astype(str)+' / '+b.amount_bin.astype(str)+' / night='+b.night_flag.astype(int).astype(str)
for col,bins in [('amount_ratio_median',[1,2,5,10]),('recent_count_1h',[0,1,3]),('same_recipient_count_7d',[0,1,3]),('amount_zscore',[0,1,2,3])]:
    b[col]=pd.cut(b[col],[-np.inf,*bins,np.inf]).astype(str)
rates=[]
conc=[]
for target in [0,1]:
    data=b[b.target==target]
    for col in ['request_type','hour','amount_bin','high','joint','night_flag','amount_ratio_median','amount_zscore','recent_count_1h','same_recipient_count_7d','is_new_recipient']:
        dd=data[data.request_type=='이체'] if 'recipient' in col else data
        for val,g in dd.groupby(col,observed=True):
            for key,total in errors.loc[g.index].sum().items():
                background=errors.loc[dd.index,key].mean()
                rates.append(dict(target=target,model=key,feature=col,value=val,n=len(g),errors=total,
                    rate=total/len(g),base=background,rr=total/len(g)/background if background else None))
    for key in errors:
        t=errors.loc[data.index,key].groupby(data.account).agg(['size','sum']).sort_values(['sum','size'],ascending=False)
        for i,(size,num) in enumerate(t.itertuples(index=False,name=None)):
            conc.append(dict(target=target,model=key,rank=i+1,n=size,errors=num,rate=num/size))
save('error_rates',rates)
save('accounts',conc)
