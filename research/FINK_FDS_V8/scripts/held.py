from data import *

raw,a,b=load()
identity=manifest.with_name('development_identity.csv')
events=v3/'data/sequence_events.parquet'
hashes=json.loads(manifest.with_name('manifest_sha256.json').read_text())
for path in (events,identity):
    assert digest(path)==hashes[path.name]
ids=pd.read_csv(identity,dtype={'request_id':str},index_col='request_id')
event=pd.read_parquet(events,columns=['account_start','event_time_ns'])
q=event.iloc[ids.loc[b.index,'event_position']]
assert np.array_equal(q.event_time_ns,b.created_at.array.asi8)
d=b[(q.account_start.to_numpy()%5)==0]
y=d.target.to_numpy()
pos,neg=sum(y),len(d)-sum(y)
ref=pd.read_csv(v7/'final.csv').query("dataset=='unseen_accounts'").set_index('name')
rows,curves=[],[]
for k,r in ref.iterrows():
    mdl=model(v7/(k+'.txt'))
    p=mdl.predict(d[mdl.feature_name()],num_threads=3)
    assert sum((p>=cut)&(y==1))==r.tp and sum((p>=cut)&(y==0))==r.fp
    assert abs(m.average_precision_score(y,p)-r.ap)<1e-10
    precision,recall,t=m.precision_recall_curve(y,p)
    curves.append(pd.DataFrame(dict(model=k,precision=precision,recall=recall,threshold=np.r_[t,np.nan])))
    ok=t[neg-np.searchsorted(np.sort(p[y==0]),t)<=neg*1260/44550]
    for label,c in [('fixed',cut),('R90',np.sort(p[y==1])[-int(np.ceil(pos*.9))]),
                    ('R409',np.sort(p[y==1])[-int(np.ceil(pos*409/450))]),
                    ('FP1260',ok[0] if len(ok) else np.nextafter(p.max(),np.inf)),
                    ('best_F1',t[np.argmax(2*precision*recall/(precision+recall+1e-18))])]:
        tn,fp,fn,tp=m.confusion_matrix(y,p>=c).ravel()
        rows.append(dict(model=k,policy=label,cut=c,tp=tp,fp=fp,fn=fn,tn=tn,recall=tp/pos,
            precision=tp/(tp+fp) if tp+fp else None,fpr=fp/neg,f1=2*tp/(2*tp+fp+fn),ap=r.ap,
            roc_auc=m.roc_auc_score(y,p)))
assert len(rows)==25
save('held_thresholds',rows)
pd.concat(curves).to_csv(out/'held_pr.csv.gz',index=False,compression='gzip')
print(len(d),pos,neg)
