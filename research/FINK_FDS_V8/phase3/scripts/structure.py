from generators.account_profile import *
from sklearn.tree import DecisionTreeClassifier
from sklearn.metrics import roc_auc_score
from scipy.stats import ks_2samp,wasserstein_distance
from scipy.special import xlogy

def measure(x,y):
    u=x[y==0]
    v=x[y==1]
    s=np.sqrt((u.var()+v.var())/2)
    return dict(smd=(v.mean()-u.mean())/s if s else None,ks=ks_2samp(u,v,method='asymp').statistic,
                wd=wasserstein_distance(u,v))

def mi(count,total,n,k):
    neg=total-count
    return (xlogy(count,count/(total*k/n))+xlogy(neg,neg/(total*(n-k)/n))).sum(axis=-1)/n

def diagnose(d,stage,seed,tag,gate=True):
    rows=[]; rates=[]; summaries=[]; metrics=[]; roles={}
    for role in P['roles']:
        g=d[d.role==role]
        y=g.target.to_numpy()
        n,k=len(g),int(y.sum())
        assert n==P[stage]['n'][P['roles'].index(role)] and k==round(n*P['positive'][P['roles'].index(role)])
        x=g[['length','pos','first','last','size','prior7']].astype(int).copy()
        x['mod10']=g.account%10
        x['mod11']=g.account%11
        x['exposure']=np.floor(g.age/15).astype(int)
        x['activity']=g.groupby('account').time.transform('size')
        raw=x.to_numpy()
        roles[role]=(raw,y,set(g.prior7[y==1]))
        codes=[]; totals=[]; obs=[]; offsets=[0]
        for col in list(x)+['account','amount','hour','kind','age','frequency']:
            if col=='frequency':
                z=g.groupby('account').time.agg(['size','min','max'])
                for field,val in [('frequency',z['size']),('span_days',(z['max']-z['min'])/DAY)]:
                    summaries.append(dict(role=role,field=field,**val.describe().to_dict()))
                continue
            v=x[col].to_numpy() if col in x else g[col].to_numpy()
            if col!='kind':
                metrics.append(dict(role=role,feature=col,**measure(v,y)))
            if col=='amount': v=np.digitize(v,[50000,100000,500000,1000001,5000001])
            if col=='age': v=v.astype(int)//7
            levels,idx=np.unique(v,return_inverse=True)
            total=np.bincount(idx)
            pos=np.bincount(idx[y==1],minlength=len(total))
            val=mi(pos,total,n,k)
            cv=np.sqrt((((pos-total*k/n)**2)/(total*(k/n)*(1-k/n))).sum()/n)
            rows.append(dict(role=role,field=col,mi=val,cramers_v=cv))
            rates.extend(dict(role=role,field=col,value=v,n=t,positive=p,rate=p/t) for v,t,p in zip(levels,total,pos))
            if col in x:
                codes.append(idx+offsets[-1]); totals.append(total); obs.append(val)
                offsets.append(offsets[-1]+len(total))
        encoded=np.column_stack(codes)
        total=np.concatenate(totals)
        r=rng(seed,role,'perm')
        ge=0
        for _ in range(P['permutations']):
            c=np.bincount(encoded[r.choice(n,k,replace=False)].ravel(),minlength=len(total))
            neg=total-c
            stat=np.add.reduceat(xlogy(c,c/(total*k/n))+xlogy(neg,neg/(total*(n-k)/n)),offsets[:-1])/n
            ge+=stat.max()>=max(obs)-1e-12
        summaries.append(dict(role=role,field='perm',p=(ge+1)/(P['permutations']+1),max_mi=max(obs),
                              unique_positive_7d=len(roles[role][2])))
    train,valid=roles['fit'],roles['comparison']
    tree=DecisionTreeClassifier(max_depth=4,min_samples_leaf=50,random_state=seed)
    tree.fit(*train[:2])
    auc=roc_auc_score(valid[1],tree.predict_proba(valid[0])[:,1])
    prefix=Path('results')/f'{stage}_{seed}_{tag}'
    for label,values in [('assoc',rows),('rates',rates),('statistics',metrics),('summary',summaries)]:
        pd.DataFrame(values).to_csv(str(prefix)+'_'+label+'.csv',index=False)
    pv=min(row['p'] for row in summaries if row['field']=='perm')
    res=dict(auc=auc,min_p=pv,overlap=len(train[2]&valid[2]),min_distinct=min(len(j[2]) for j in roles.values()))
    res['passed']=bool(abs(auc-.5)<=P[stage+'_auc_limit'] and pv>=.01/(4*len(P[stage]['seeds'])) and res['overlap'] and res['min_distinct']>1)
    print(prefix,res)
    Path(str(prefix)+'_gate.json').write_text(json.dumps(res,indent=2))
    if gate: assert res['passed'],res

def controls(d,seed):
    g=d[d.role=='fit']
    n=len(g); k=g.target.sum()
    rows=[]
    for key,eligible in [('length',g.length==9),('terminal',g['last']),('slot',g.account%10==5),('periodic',g['rank']%10==0),('independent',g.target==1)]:
        ids=np.where(eligible)[0]
        mask=np.zeros(n,dtype=bool)
        mask[rng(seed,key).choice(ids,min(len(ids),k),replace=False)]=True
        for field,x in [('length',g.length),('terminal',g['last']),('slot',g.account%10),('periodic',g['rank']%10)]:
            code=pd.factorize(x)[0]
            t=np.bincount(code)
            rows.append(dict(control=key,field=field,n=n,positive=mask.sum(),mi=mi(np.bincount(code[mask],minlength=len(t)),t,n,mask.sum())))
    pd.DataFrame(rows).to_csv(f'results/controls_{seed}.csv',index=False)
