from external import *
from features.compute import compute

def getx(d,msk):
    return pd.concat(compute(d,msk,brief=True),ignore_index=True)
def oneoff():
    d=load('stress')
    selected=d[(d.scenario=='N2')&(d.amount==20000000)]
    assert len(selected)==60
    d=d[d.account.isin(selected.account)].copy()
    pol=['A0','A1','A2','A3','A4_7','A4_14','A4_30','A4_60','A4_90','A5','A6','normalMean','clip']
    results=[]
    models={k:readmodel(k+'_42') for k in pol}
    for stage,when in [('before',selected.time-1),('event',selected.time),('observed',selected.time+.5),
            ('appealed',selected.appealed+1),('confirmed',selected.available-1),
            ('equal',selected.available),('received',selected.available+1),('end',selected.time+36*D)]:
        for amt in [50000,20000000]:
            # A probe is evaluated once per account without appending other probes.
            if stage=='event' and amt==20000000:
                sample=d.reset_index(drop=True)
                mask=sample.amount.eq(amt)
            else:
                probes=selected.assign(time=when.values,amount=amt,request=-1,state='pending',available=np.nan)
                sample=pd.concat([d if stage!='event' else d[d.amount!=20000000],probes]).sort_values(['account','time']).reset_index(drop=True)
                mask=sample.request.eq(-1)
            x=getx(sample,mask)
            assert len(x)==60
            assert x.C__high.eq(int(stage in ['received','end'])).all()
            for name,v in models.items():
                p=predict(v,x)
                center=x[name+'__center']
                results.append(dict(policy=name,stage=stage,amount=amt,n=len(x),present=center.count(),
                    median=center.median(),mean=center.mean(),score=p.mean(),alerts=(p>=frozen['cuts'][name+'_42']['recall']).sum()))
    save('oneoff',results)
    x=pd.read_parquet(path('stress'))
    d=meta('stress')
    msk=d.account.isin(selected.account)
    real=[]
    for name,v in models.items():
        p=predict(v,x)
        for k,mask in [('event',msk&d.amount.eq(20000000)),('after',msk&(d.time>106*D))]:
            real.append(dict(name=name,period=k,n=sum(mask),score=p[mask].mean(),alerts=sum(p[mask]>=frozen['cuts'][name+'_42']['recall'])))
    save('actual_oneoff',real)

def contamination():
    parts=[];changes=[]
    for br in branches:
        d=load(br)
        ix=targets(d,br)
        initial=getx(d,ix)
        y=d.target[ix].values.astype(int)
        selected=d[ix].reset_index(drop=True)
        # Oracle is a diagnostic comparison only: the eventual truth is never used in the fit table.
        o=d.copy()
        o['available']=o.time
        o['state']=np.where(o.target.eq(1),'fraud','normal')
        oracle=getx(o,ix)
        v=readmodel('A5_42')
        t=frozen['cuts']['A5_42']['recall']
        for days in [0,1,7,14,30,90]:
            z=d.copy()
            z['available']+=days*D
            x=getx(z,ix) if days else initial
            p=predict(v,x)
            m=assess(selected,p,t)
            parts.append(dict(branch=br,delay=days,present=x.A5__center.notna().sum(),
                mean_confirmed=x.C__confirmed.mean(),**m))
        for k in ['A0','A1','A2','A3','A4_30','A5','A6','defined','clip','normalMean']:
            # Same function of the same observed events, with oracle fraud excluded in a separate replay.
            field=k+'__center'
            cen=initial[field]
            # Isolate unverified fraud in mean/median comparisons via a reference, same 30d window.
            ref=oracle['normalMean__center' if k in ['A1','normalMean'] else 'A5__center']
            common=cen.notna()&ref.notna()
            delta=(cen-ref).abs()[common]
            changes.append(dict(branch=br,name=k,coverage=cen.notna().mean(),overlap=common.sum(),
                mae=delta.mean(),median=delta.median(),changed=(delta>0).mean()))
    save('delay',parts);save('contamination',changes)
    # Hold trees fixed while only the source of the center changes.
    d,x=combined()
    paired=[]
    for model,alt in [('A1','normalMean'),('A2','A5'),('A2','defined'),('A2','clip'),('A5','A2')]:
        v=readmodel(model+'_42');t=frozen['cuts'][model+'_42']['recall']
        for key in [model,alt]:
            z=x[v.feature_name()].copy()
            for col in z:
                if col.startswith(model+'__'):z[col]=x[col.replace(model+'__',key+'__')]
            paired.append(dict(model=model,source=key,**assess(d,predict(v,z),t)))
    save('feedback_pairs',paired)
    print('profiles complete')
