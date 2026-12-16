from evaluation import *
frozen=json.loads(Path('config/frozen.json').read_text())
choice=json.loads(Path('config/selection.json').read_text())
assert frozen['selection']==sha(Path('config/selection.json'))
branches=['pilot42','pilot77','pilot202']
main=list(dict.fromkeys(['B0','B1','B2','B3','B4','B5','B6','B7','A0','A1','A2','A3','A5','A6','A4_30','clip','normalMean','defined',choice['personal'],choice['profile']]))
focus=list(dict.fromkeys(['B0','B2','B6','B7','A0','A1','A2','A5','A6',choice['personal'],choice['profile']]))
def grouped(d,p,t,field,rows,name):
    for v,idx in d.groupby(field,observed=True).indices.items():
        y=d.target.values[idx].astype(int)
        rows.append(dict(name=name,field=field,value=v,**measure(y,p[idx],t),**rank(y,p[idx])))
def combined():
    d=pd.concat([meta(k).assign(source=k) for k in branches],ignore_index=True)
    d['account']=pd.factorize(pd.MultiIndex.from_frame(d[['source','account']]))[0]
    x=pd.concat([pd.read_parquet(path(k)) for k in branches],ignore_index=True)
    assert np.array_equal(x.request,d.request) and d.request.is_unique
    d['hour']=d.time%D//3600
    d['night_group']=np.select([x.H__habitual.isna(),x.H__habitual>=.5],
                                ['unknown','habitual'],default='other')
    d['freq']=pd.cut(x.F__count_d7,[-1,0,4,9,19,np.inf]).astype(str)
    d['payee']=pd.cut(x.B__recipient,[-1,0,2,5,np.inf]).astype(str)
    d['period']=d.drift+'/'+d.phase
    d['zone']=np.select([d.amount>5000000,d.amount<=50000],['high','small'],default='middle')
    return d,x
def panel():
    d,x=combined()
    scores={};rows=[];segments=[];drifts=[];recover=[];prs=[]
    for label,ts in frozen['cuts'].items():
        name,seed=label.rsplit('_',1)
        if choice['models'][label]['branch']!='long':continue
        p=predict(readmodel(label),x)
        scores[label]=p
        for policy,t in ts.items():
            rows.append(dict(name=name,seed=seed,policy=policy,**assess(d,p,t)))
        if seed!='42' or name not in main: continue
        t=ts['recall']
        for field in ['hour','freq','payee','source','env','night_group','period','scenario','zone']:
            grouped(d,p,t,field,segments,name)
        prec,rec,thr=m.precision_recall_curve(d.target,p)
        prs.append(pd.DataFrame(dict(name=name,precision=prec,recall=rec,threshold=np.r_[thr,np.nan])))
        base=(d.env=='future')&(d.target==0)
        ref=np.mean(p[base]>=t)
        z=d.assign(alert=p>=t)
        z['day']=np.floor((z.time-z.change_at)/D)
        for k in ['abrupt','growth','clock','return','more','less','payee']:
            g=z[(z.drift==k)&(z.phase!='none')]
            steady=0;when=None
            for day in range(53):
                u=g[(g.day>=max(0,day-6))&(g.day<=day)&(g.target==0)]
                rate=u.alert.mean()
                steady=steady+1 if day>=6 and len(u)>=30 and rate<=ref+.01 else 0
                if steady==3 and when is None:when=day-2
                drifts.append(dict(name=name,drift=k,day=day,normal=len(u),fp=u.alert.sum(),fpr=rate,reference=ref))
            later=g[g.day>=when] if when is not None else g.iloc[:0]
            pos=later[later.target==1]
            post=g[(g.day>=0)&(g.target==0)]
            recover.append(dict(name=name,drift=k,days=when,censored=when is None,
                n_post=len(post),fp_post=post.alert.sum(),positive_after=len(pos),recall_after=pos.alert.mean(),
                first7_fpr=post[post.day<7].alert.mean()))
    save('pilot',rows);save('segments',segments);save('adaptation',recover);save('rolling',drifts)
    pd.DataFrame(scores).assign(request=d.request).to_parquet('data/pilot_scores.parquet',index=False)
    pd.concat(prs).to_csv('results/pr.csv',index=False)
    # Paired resampling by account within each data-generation seed.
    y=d.target.to_numpy(int)
    r=np.random.default_rng(8101)
    blocks=[np.unique(d.account[d.source==s]) for s in branches]
    counts=np.hstack([r.multinomial(len(b),np.full(len(b),1/len(b)),size=1000) for b in blocks])
    assert np.array_equal(np.concatenate(blocks),np.arange(d.account.nunique()))
    idx=d.account.to_numpy()
    def agg(z):return np.bincount(idx,weights=z,minlength=counts.shape[1])
    bp=counts@agg(y);bn=counts@agg(1-y)
    intervals=[]
    for name in focus:
        label=name+'_42'
        p=scores[label]
        a=p>=frozen['cuts'][label]['recall']
        vals={'recall':counts@agg(a*y)/bp,'fpr':counts@agg(a*(1-y))/bn}
        if name=='B0': reference=vals
        for k,v in vals.items():
            for key,w in [(k,v),(k+'_diff',v-reference[k])]:
                low,mid,high=np.percentile(w,[2.5,50,97.5])
                intervals.append(dict(name=name,metric=key,lower=low,median=mid,upper=high))
    save('bootstrap',intervals)
    return d,x
def stress():
    rows=[];u=[]
    for branch in ['stress','F8']:
        d=meta(branch);x=pd.read_parquet(path(branch))
        msk=d.role.eq('anchor')&d.target.notna()
        for name in main:
            label=name+'_42'
            p=predict(readmodel(label),x)
            t=frozen['cuts'][label]['recall']
            rows.append(dict(branch=branch,name=name,**assess(d[msk],p[msk],t)))
            if branch=='stress':
                for scenario in ['F5','N2','N3','F6','F7']:
                    mask=msk&d.scenario.eq(scenario)
                    rows.append(dict(branch=scenario,name=name,**assess(d[mask],p[mask],t)))
                a=pd.read_parquet(P/'stress/branches.parquet')
                ref=pd.Series(p,index=d.request)
                a['score']=ref.loc[a.request].to_numpy()
                assert a.groupby('request').score.nunique().eq(1).all()
                u.append(dict(name=name,pairs=a.request.nunique(),**rank(a.target.to_numpy(),a.score.values)))
    save('stress',rows);save('identical',u)
if __name__=='__main__':
    panel()
    stress()
    print('evaluation complete')
