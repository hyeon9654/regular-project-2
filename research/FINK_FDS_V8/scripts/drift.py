from data import *
from scipy.stats import ks_2samp,wasserstein_distance

raw,a,b=load()
v=model(v7/'ML13_combo_42.txt')
cols=list(dict.fromkeys(v.feature_name()+['hour','time_rarity','request_count_7d','same_type_count_7d','history_count','amount_zscore','recipient_prior_count','hour_probability']))
rows,assoc,dups=[],[],[]
for d in [a,b]:
    d['recipient']=raw.loc[d.index,'to_account_no']
    d['round_amount']=d.amount//10000
    d['ten_min']=d.hour*6+d.created_at.dt.minute//10
    d['minute']=d.created_at.dt.minute
    d['typecode']=d.request_type.cat.codes
    d['train_prior']=d.account.isin(a.account)
    d['prior_pair']=pd.MultiIndex.from_frame(d[['account','recipient']]).isin(
        pd.MultiIndex.from_frame(a.loc[a.recipient.notna(),['account','recipient']]))
    d['flag']=model(v2/spec['path']).predict(d[base],num_threads=3)>=cut
    fields=['hour','minute','night_flag','request_type','amount','is_new_recipient','same_recipient_count_7d','transaction_count_24h','activity_ratio_24h_7d','request_count_7d','type_share']
    for col in fields:
        tab=d.groupby(col,observed=True,dropna=False).target.agg(['size','sum']).reset_index()
        tab.columns=['value','n','positive']
        tab['risk']=tab.positive/tab.n
        tab['feature']=col
        tab['split']=d.split.iloc[0]
        assoc.append(tab if col!='amount' else tab[tab.n>=10])
pd.concat(assoc).to_csv(out/'rules.csv',index=False,encoding='utf-8-sig')
for k in ['warmup','train','validation']:
    d=raw[raw.split==k]
    print(k,len(d),d.account_id.nunique(),d.created_at.min(),d.created_at.max())
for label,keys in [('request',['account','created_at','amount','request_type','recipient']),
                   ('V2',base),('near',['account','ten_min','round_amount','request_type','recipient']),
                   ('pattern',['ten_min','round_amount','request_type'])]:
    joint=pd.concat([a[keys],b[keys]])
    h=pd.util.hash_pandas_object(joint,index=False).to_numpy()
    for target in [0,1]:
        mask=b.target==target
        hval=h[len(a):][mask]
        dups.append(dict(key=label,target=target,n=mask.sum(),hit=np.isin(hval,h[:len(a)]).sum(),
                         same_label=np.isin(hval,h[:len(a)][a.target==target]).sum(),
                         opposite=np.isin(hval,h[:len(a)][a.target!=target]).sum()))
save('duplicates',dups)
acc=[]
for split,d in [('train',a),('validation',b)]:
    for target,g in d.groupby('target'):
        tr=g[g.request_type=='이체']
        acc.append(dict(split=split,target=target,n=len(g),accounts=g.account.nunique(),
            shared_accounts=g.loc[g.account.isin((a if split=='validation' else b).account),'account'].nunique(),
            transfers=len(tr),prior_train_pair=tr.prior_pair.sum() if split=='validation' else None,
            prior_7d=(g.request_count_7d>0).sum(),median=g.amount.median(),night=g.night_flag.mean(),
            hours=g.hour.nunique(),same_account_time=g.duplicated(['account','created_at'],keep=False).sum()))
save('population',acc)

for col in cols:
    x=a[col] if col!='request_type' else a.typecode
    z=b[col] if col!='request_type' else b.typecode
    edges=np.unique(x.dropna().quantile(np.arange(.1,1,.1)))
    if x.nunique()<=20:
        edges=np.sort(x.dropna().unique())[:-1]
    def binning(u):
        return np.where(u.isna(),len(edges)+1,np.searchsorted(edges,u))
    tx,tz=binning(x),binning(z)
    for split,d,values,bins in [('train',a,x,tx),('validation',b,z,tz)]:
        rows.append(dict(feature=col,split=split,mi_label=m.mutual_info_score(d.target,bins),
                         corr_label=values.corr(d.target) if values.nunique()>1 else None))
    for y in [0,1]:
        u,w=x[a.target==y],z[b.target==y]
        left,right=u.dropna().astype(float),w.dropna().astype(float)
        f,g=[np.bincount(bb[mask],minlength=len(edges)+2)/mask.sum() for bb,mask in [(tx,a.target==y),(tz,b.target==y)]]
        psi=((f-g)*np.log((f+1e-6)/(g+1e-6))).sum()
        kd=ks_2samp(left,right,method='asymp')
        scale=np.sqrt((left.var()+right.var())/2)
        rows.append(dict(feature=col,target=y,n_train=len(u),n_valid=len(w),miss_train=u.isna().mean(),
            miss_valid=w.isna().mean(),train_median=left.median(),valid_median=right.median(),
            ks=kd.statistic,p=kd.pvalue,wasserstein=wasserstein_distance(left,right),
            smd=(right.mean()-left.mean())/scale if scale else None,psi=psi,
            mi_split=m.mutual_info_score(None,None,contingency=np.array([f*len(u),g*len(w)]).round().astype(int))))
save('drift',[r for r in rows if 'ks' in r])
save('association',[r for r in rows if 'ks' not in r])
for split,d in [('train',a),('validation',b)]:
    for y in [0,1]:
        sub=d.loc[d.target==y,cols].copy()
        sub['request_type']=sub.request_type.cat.codes
        sub.corr().to_csv(out/f'correlation_{split}_{y}.csv')

# Invert the SQL account permutation on observed rows only.
blocks=[]
for name,d,shift,count,start,days in [('train',a,0,23100,'2026-06-01',92),('validation',b,3,4500,'2026-09-01',45)]:
    slot=raw.account_id.astype('int64').rank(method='dense').astype('int64').loc[d.index]
    first=1+((slot-1-601*shift)*pow(7919,-1,10000))%10000
    age=(d.created_at-pd.Timestamp(start)).dt.total_seconds()
    est=1+(age-7*86400)*(count-1)/((days-7)*86400-60)
    no=first+10000*np.rint((est-first)/10000).astype(int)
    assert no.between(1,count).all() and no.nunique()==count
    positive=no%11!=0 if shift==0 else no%10==0
    ordinal=no-no//11 if shift==0 else no//10
    scenario=np.where(positive,1+(ordinal-1+shift)%10,np.where((no//17+shift)%3!=0,0,1+(no//11+shift)%10))
    d['scenario']=scenario
    d['terminal']=d.created_at==d.created_at.groupby(no).transform('max')
    d['block_size']=no.groupby(no).transform('size')
    assert (d.block_size==np.where(positive&(shift==0),9,10)).all()
    assert (d.target==(positive&d.terminal)).all() and d.terminal.sum()==count
    assert (d.terminal==(d.request_count_7d==9)).all() if shift else True
    expected=np.select([np.isin(scenario,[1,5,6,7,9]),np.isin(scenario,[2,3,4,8,10])],
                       ['이체','출금'],default='일반')
    check=d.terminal & (scenario!=0)
    assert (d.request_type.astype(str)[check]==expected[check]).all()
    d['slot_mod10']=slot%10
    for col in ['scenario','block_size','slot_mod10','terminal']:
        for (val,y),g in d.groupby([col,'target']):
            blocks.append(dict(split=name,key=col,value=val,target=y,n=len(g),alerts=g.flag.sum(),
                err=(g.flag!=y).sum(),median_amount=g.amount.median(),night=g.night_flag.mean(),
                median_activity=g.activity_ratio_24h_7d.median(),median_share=g.type_share.median()))
save('blocks',blocks)
print('block audit passed')
