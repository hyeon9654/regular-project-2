from common import *
from sklearn import metrics as m
import lightgbm as lgb

def readmodel(name):
    return lgb.Booster(model_str=Path('models/'+name+'.txt').read_text(encoding='utf8'))

def predict(v,x):
    return v.predict(x[v.feature_name()],num_threads=2)
def cuts(y,p):
    # Include all boundary ties or none if the capacity would be exceeded.
    pos=np.sort(p[y==1])
    neg=np.sort(p[y==0])[::-1]
    cap=int(len(neg)*1260/44550)
    return dict(fixed=CUT,recall=pos[-int(np.ceil(len(pos)*409/450))] if len(pos) else np.nan,
        fpr=np.nextafter(neg[cap],np.inf) if len(neg) else np.nan)
def measure(y,p,t):
    y=np.asarray(y);p=np.asarray(p)
    tp=int(((p>=t)&(y==1)).sum());fp=int(((p>=t)&(y==0)).sum())
    fn=int((y==1).sum()-tp);tn=int((y==0).sum()-fp)
    safe=lambda a,b:a/b if b else np.nan
    return dict(cut=t,n=len(y),tp=tp,fp=fp,fn=fn,tn=tn,recall=safe(tp,tp+fn),
        precision=safe(tp,tp+fp),fpr=safe(fp,fp+tn),f1=safe(2*tp,2*tp+fp+fn) if tp+fn else np.nan)
def rank(y,p):
    if len(np.unique(y))!=2:return dict(ap=np.nan,pr_auc=np.nan,roc=np.nan,ap1=np.nan)
    prec,rec,_=m.precision_recall_curve(y,p)
    weights=np.where(y==1,.01/y.mean(),.99/(1-y.mean()))
    return dict(ap=m.average_precision_score(y,p),pr_auc=m.auc(rec,prec),roc=m.roc_auc_score(y,p),
                ap1=m.average_precision_score(y,p,sample_weight=weights))
def assess(d,p,t):
    y=d.target.to_numpy(int)
    r=rank(y,p)
    flags=measure(y,p,t)
    c=cuts(y,p)
    a=measure(y,p,c['recall'])
    b=measure(y,p,c['fpr'])
    cap=np.nextafter(np.sort(p)[::-1][int(.05*len(p))],np.inf)
    hi=(y==0)&(d.amount.values>5000000)
    low=(y==1)&(d.amount.values<=50000)
    counts=d.account[(p>=t)&(y==0)].value_counts()
    return dict(**r,**flags,matched_fp=a['fp'],matched_tp=a['tp'],matched_recall=b['recall'],
         budget_recall=measure(y,p,cap)['recall'],high_fpr=(p[hi]>=t).mean() if hi.any() else np.nan,
         small_recall=(p[low]>=t).mean() if low.any() else np.nan,
         repeat_accounts=int(sum(counts>=2)),repeat_fp=int((counts-1).sum()))
