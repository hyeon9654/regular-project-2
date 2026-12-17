from common import *
import warnings
warnings.filterwarnings("ignore",category=RuntimeWarning)
windows={5:'m5',60:'h1',1440:'d1',10080:'d7',43200:'d30',129600:'d90',259200:'d180'}
def div(a,b):return np.divide(a,b,out=np.full(np.broadcast_shapes(np.shape(a),np.shape(b)),np.nan),where=np.asarray(b)!=0)
def avg(a):return np.nanmean(a,axis=1)
def med(a):return np.nanmedian(a,axis=1)
def quant(a,q):
    # Common past-only row quantile interpolation without materializing a long-form table.
    ordered=np.sort(a,axis=1)
    n=np.isfinite(ordered).sum(1)
    rank=np.maximum(0,n-1)*q
    i=np.arange(len(n))
    return ordered[i,np.floor(rank).astype(int)]*(1-rank%1)+ordered[i,np.ceil(rank).astype(int)]*(rank%1)

def compute(d,rows,brief=False,delay=None):
    t=d.time.to_numpy()
    amount=d.amount.to_numpy(float)
    k=pd.Categorical(d.kind,categories=TYPES).codes
    assert (k>=0).all()
    pay=d.recipient.to_numpy()
    hour=t%D//3600
    angle=2*np.pi*(t%D)/D
    day=t//D%7
    a=d.account.to_numpy()
    start=d.groupby('account').time.transform('min').to_numpy()
    count=d.groupby('account').cumcount().to_numpy()
    time_index=(a-a.min()).astype(float)*500*D+t
    # Accounts with large numeric IDs are ranked first for precision.
    time_index=pd.factorize(a)[0].astype(float)*500*D+t
    assert np.all(np.diff(time_index)>0)
    avail=d.available.to_numpy(float)
    normal=d.state.eq('normal').to_numpy()
    final=d.state.isin(['normal','fraud']).to_numpy()
    if delay is not None:avail=np.where(final,t+delay*D,np.nan)
    prev_new=(pay>=0)&(d.groupby(['account','recipient']).cumcount().to_numpy()==0)
    fit=d.role.eq('fit').to_numpy()
    sl=np.argsort(t[fit])
    ft=t[fit][sl]; fs=np.r_[0,np.cumsum(amount[fit][sl])]
    allrows=np.flatnonzero(rows)
    for lo in range(0,len(allrows),1536):
        i=allrows[lo:lo+1536]
        j=i[:,None]-np.arange(1,max(int(count[i].max()),2)+1)
        ok=(j>=0)&(a[j]==a[i,None])&(t[j]<t[i,None])
        age=(t[i,None]-t[j])/D
        px=amount[i]; col=px[:,None]
        h=np.where(ok,amount[j],np.nan)
        valid=ok&(avail[j]<t[i,None])
        safe=valid&normal[j]
        total=count[i]
        ff=np.searchsorted(ft,t[i],side='left')
        pop=div(fs[ff],ff)
        feat={}
        def add(group,**values):
            for key,v in values.items(): feat[group+'__'+key]=v
        last=np.where(total>0,t[i]-t[i-1],np.nan)
        same=ok&(pay[i,None]==pay[j])&(pay[i,None]>=0)
        add('B',amount=px,kind=k[i],night=(hour[i]>=1)&(hour[i]<=5),prior=total,mean=avg(h),gap=last,
            recipient=np.where(pay[i]>=0,same.sum(1),np.nan))
        for w,label in windows.items():
            mature=t[i]-start[i]>=w*60
            mask=ok&(age<=w/1440)
            num=mask.sum(1)
            add('B' if label in ('h1','d1') else 'F',**{'count_'+label:np.where(mature,num,np.nan)})
            if brief:continue
            z=np.where(mask&mature[:,None],h,np.nan)
            mu=avg(z);mid=med(z)
            q1,q3=quant(z,.25),quant(z,.75)
            mad=med(np.abs(z-mid[:,None]))
            pct=div(((z<col)+.5*(z==col)).sum(1),np.isfinite(z).sum(1))
            for key,value in dict(mean=mu,median=mid,std=np.nanstd(z,axis=1,ddof=1),mad=mad,iqr=q3-q1,
                    p25=q1,p75=q3,p90=quant(z,.90),p95=quant(z,.95),ratio_mean=div(px,mu),ratio_med=div(px,mid),
                    pct=pct,robust=div(px-mid,1.4826*mad),high=np.where(mature,(z>5000000).sum(1),np.nan)).items():
                feat['M__'+label+'_'+key]=value
        if not brief:
            def win(days):
                return ok&(age<=days)
            recent=win(7); month=win(30); long=win(90)
            typed=np.where(long&(k[j]==k[i,None]),h,np.nan)
            add('T',mean=avg(typed),median=med(typed),std=np.nanstd(typed,axis=1,ddof=1),
                ratio=div(px,med(typed)),pct=div(((typed<col)+.5*(typed==col)).sum(1),np.isfinite(typed).sum(1)))
            def clock(mask):
                s=avg(np.where(mask,np.sin(angle[j]),np.nan))
                c=avg(np.where(mask,np.cos(angle[j]),np.nan))
                strength=np.hypot(s,c)
                return np.where(strength>1e-8,np.arctan2(s,c),np.nan),strength
            center,strength=clock(long)
            short,_=clock(month)
            distance=lambda u,v:np.abs((u-v+np.pi)%(2*np.pi)-np.pi)*12/np.pi
            hc=((hour[j]==hour[i,None])&long).sum(1)
            prob=np.where(long.any(1),(hc+1)/(long.sum(1)+24),np.nan)
            add('H',hour=hour[i],minute=t[i]%3600//60,weekday=day[i],sin=np.sin(angle[i]),cos=np.cos(angle[i]),
                week_sin=np.sin(day[i]*2*np.pi/7),week_cos=np.cos(day[i]*2*np.pi/7),
                probability=prob,rarity=-np.log(prob),hour_count=hc,distance=distance(angle[i],center),
                strength=strength,shift=distance(short,center),joint=day[i]*24+hour[i],
                habitual=div((long&(hour[j]>=1)&(hour[j]<=5)).sum(1),long.sum(1)))
            gaps=np.where(ok[:,1:],-np.diff(t[j],axis=1)/D,np.nan)
            cv=div(np.nanstd(gaps,axis=1),avg(gaps))
            add('F',mean_gap=avg(gaps),median_gap=med(gaps),sd_gap=np.nanstd(gaps,axis=1),cv=cv,
                regular=np.where(total>=5,(cv<.35).astype(float),np.nan),
                weekly=avg(np.where(np.isfinite(gaps),np.cos(2*np.pi*gaps/7),np.nan)),
                rate=div(recent.sum(1)*30,month.sum(1)*7),trend=recent.sum(1)-(month.sum(1)-recent.sum(1))*7/23)
            transfer=pay[i]>=0
            tr=ok&(pay[j]>=0)
            v=np.where(same,h,np.nan)
            add('R',new=np.where(transfer,~same.any(1),np.nan),mean=avg(v),median=med(v),sd=np.nanstd(v,axis=1),
                count7=np.where(transfer,(same&recent).sum(1),np.nan),last=np.nanmin(np.where(same,age,np.nan),axis=1),
                share=np.where(transfer,div(same.sum(1),tr.sum(1)),np.nan),
                new_ratio=div((month&prev_new[j]).sum(1),(month&tr).sum(1)),
                diversity=(ok&prev_new[j]).sum(1),
                change=div((same&month).sum(1),(tr&month).sum(1))-div((same&long).sum(1),(tr&long).sum(1)))
            early=long&~recent
            add('L',shift=div(avg(np.where(recent,h,np.nan)),avg(np.where(early,h,np.nan))),
                long_ratio=div(px,med(np.where(win(180),h,np.nan))),freq_delta=recent.sum(1)/7-early.sum(1)/83,
                shift_time=distance(clock(recent)[0],center),age=(t[i]-start[i])/D,
                chg=div(med(np.where(month,h,np.nan)),med(np.where(win(180)&~month,h,np.nan))))
            add('V7',activity=div(7*win(1).sum(1),recent.sum(1)),type_share=div((recent&(k[j]==k[i,None])).sum(1),recent.sum(1)),
                pct=div(((h<col)+.5*(h==col)).sum(1),total),ratio=div(px,med(h)),std=np.nanstd(h,axis=1),
                sufficient=total>=5,unseen=transfer&~same.any(1),familiarity=div(same.sum(1),tr.sum(1)),hour=distance(angle[i],center))
            observed=avg(np.where(month,h,np.nan))
            n=month.sum(1)
            small=np.where(n>=5,observed,np.nan)
            for group,cen in [('missing',small),('population',np.where(n>=5,observed,pop)),
                             ('blend',div(np.nan_to_num(observed)*n+20*pop,n+20))]:
                add(group,mean=cen,ratio=div(px,cen),low=n<5)
        def weighted(value,weight):
            return div(np.nansum(value*weight,axis=1),weight.sum(1))
        monthly=ok&(age<=30); approved=monthly&safe
        known=monthly&valid&final[j]
        sm=med(np.where(approved,h,np.nan))
        lm=med(np.where(safe&(age<=90),h,np.nan))
        sn=(ok&(age<=7)).sum(1)
        ln=(safe&(age<=90)).sum(1)
        r1=sn/(sn+20);r2=ln/(ln+20)
        alpha=np.minimum(.25,div(r1,r1+r2))
        init=med(np.where(ok&(count[j]<5),h,np.nan))
        ref=np.where(ln>0,lm,init)
        short=med(np.where(ok&(age<=7),h,np.nan))
        combined=np.where(sn>0,ref+alpha*(short-ref),ref)
        add('C',confirmed=safe.sum(1),high=(safe&(h>5000000)).sum(1),confirmed_median=sm,
            ratio=div(px,sm),share=div(safe.sum(1),total))
        a2=med(np.where(monthly,h,np.nan))
        ew=.1*.9**np.arange(j.shape[1])*ok
        ew+=np.where(ok&(count[j]==0),.9**np.maximum(0,total[:,None]),0)
        centers={'A0':init,'A1':avg(np.where(monthly,h,np.nan)),'A2':a2,'A3':weighted(h,ew),
                 'A5':sm,'A6':combined,'defined':med(np.where(known,h,np.nan)),
                 'normalMean':avg(np.where(approved,h,np.nan)),
                 'clip':avg(np.where(monthly,np.clip(h,a2[:,None]/3,a2[:,None]*3),np.nan))}
        for half in [7,14,30,60,90]:
            centers['A4_'+str(half)]=weighted(h,np.exp2(-age/half,where=ok,out=np.zeros_like(age)))
        for policy,cen in centers.items():
            add(policy,center=cen,ratio=div(px,cen),logdiff=np.log1p(px)-np.log1p(cen),missing=np.isnan(cen))
        result=pd.DataFrame(feat,dtype='float32')
        assert not np.isinf(result.to_numpy()).any()
        result.insert(0,'request',d.request.values[i])
        yield result
