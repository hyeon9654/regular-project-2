from .account_profile import *

def intervene(d,seed,role,rate):
    d=d.sort_values(['account','time','rank']).reset_index(drop=True)
    n=len(d)
    c=d.account.to_numpy()
    y=labels(seed,role,n,rate)
    d['target']=y
    positive=y==1
    clean=~positive
    t=d.time.to_numpy().copy()
    day=t//DAY
    base=d.base.to_numpy()
    amount=d.amount.to_numpy().copy()
    kind=d.kind.to_numpy().copy()
    rec=d.recipient.to_numpy().copy()
    drift=d.drift.to_numpy()
    # Ensure one-off intervention occurs on a normal opportunity. No rows removed.
    first=~d.account.duplicated().to_numpy()
    norm=np.select([d.regular,(t%DAY<6*3600),d.fresh],['N3','N4','N5'],default='N1')
    norm[(drift=='growth')&(day>=127)]='N7'
    norm[(drift=='abrupt')&(day>=127)]='N8'
    norm[(d.env=='unseen_account')&first]='N9'
    candidates=clean&(drift=='return')&(day>=127)
    single=candidates & ~pd.Series(c).where(candidates).duplicated().to_numpy()
    if single.any():
        amount[single]=rng(seed,role,'large').choice([5000000,8000000,20000000],single.sum())
        amount[single&(base==50000)]=20000000
        norm[single]='N2'
        # Actual intervention day, also retained for the pre-event audit.
        changed=pd.Series(day[single],index=c[single]).reindex(c).fillna(-999).to_numpy()
        ix=drift=='return'
        d.loc[ix,'change_at']=changed[ix]*DAY
        d.loc[ix,'phase']=np.select([changed[ix]<0,day[ix]<changed[ix],single[ix]],['none','before','during'],default='after')
    choices=rng(seed,role,'scenario').choice(['F1','F2','F3','F4','F6','F7'],n)
    held=(d.env=='unseen_scenario').to_numpy()&(role=='comparison')
    choices[held]='F5'
    choices[(choices=='F3')&first]='F6'
    choices[(choices=='F7')&((d.env=='unseen_account').to_numpy()| (role=='update'))]='F4'
    scenario=np.where(positive,choices,norm)
    def hit(s): return scenario==s
    # Short gaps in both classes. Account-first events have no same-role predecessor.
    burst=clean&~first&(rng(seed,role,'burst').random(n)<.075)&(scenario=='N1')
    scenario[burst]='N6'
    for j in np.flatnonzero(burst|hit('F3')):
        t[j]=min(t[j],t[j-1]+90)
    f=hit('F1')
    amount[f]=np.maximum(base[f]*rng(seed,role,'shock').integers(4,30,f.sum()),200000)
    amount[f&(base==50000)]=5000000
    amount[hit('F6')]=rng(seed,role,'small').integers(500,50001,hit('F6').sum())
    t[hit('F2')]=day[hit('F2')]*DAY+(t[hit('F2')]%DAY+43200)%DAY
    f=hit('F7')
    kind[f]='이체'
    rec[f]=c[f]*100000+1
    t[f]=day[f]*DAY+9*3600+t[f]%28800
    f=hit('F4')|hit('F5')
    kind[f]='이체'
    rec[f]=c[f]*100000+50000+5000*(['warmup']+P['roles']+['update']).index(role)+d['rank'].to_numpy()[f]
    # Unseen joint intervention: very large transfer to new recipient at night.
    f=hit('F5')
    t[f]=day[f]*DAY+3600+t[f]%18000
    amount[f]=np.maximum(20000000,base[f]*15)
    # Resolve gaps in the actual chronological sequence after clock changes.
    sequence=np.lexsort((np.arange(n),t,c))
    for j in np.flatnonzero(np.isin(scenario[sequence],['N6','F3','N9'])):
        i=sequence[j]
        if not j or c[i]!=c[sequence[j-1]]:
            if scenario[i]=='F3':
                scenario[i]='F6'
                amount[i]=25000
            elif scenario[i]=='N6': scenario[i]='N1'
        elif scenario[i]=='N9': scenario[i]='N1'
        else: t[i]=min(t[i],t[sequence[j-1]]+90)
    d['scenario']=scenario
    d['time']=t
    d['amount']=amount
    d['kind']=kind
    d['recipient']=rec
    return d
