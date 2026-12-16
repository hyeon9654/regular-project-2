import hashlib,json
from pathlib import Path
import numpy as np
import pandas as pd

P=json.loads(Path('config/plan.json').read_text(encoding='utf-8-sig'))
DAY=86400
def rng(seed,*key):
    token=json.dumps([P['revision'],int(seed),*key],separators=(',',':')).encode()
    return np.random.Generator(np.random.PCG64(int.from_bytes(hashlib.sha256(token).digest()[:16],'big')))

def profiles(n,seed):
    r=rng(seed,'account')
    a=np.arange(n+n//10)
    group=np.full(len(a),'update',dtype='U20')
    perm=r.permutation(n)
    group[perm[:n//5]]='unseen_account'
    for k,idx in zip(['future','unseen_scenario','normal_shift','one_off_high','long_shift','delayed_feedback'],np.array_split(perm[n//5:],6)):
        group[idx]=k
    amount=r.choice([50000,100000,300000,5000000],len(a),p=[.45,.32,.18,.05])
    mu=r.choice([1,5,9,12,15,18,21],len(a),p=[.08,.05,.18,.2,.16,.2,.13])
    return pd.DataFrame(dict(account=a,env=group,base=amount,mu=mu,sd=r.uniform(.18,1,len(a)),
        activity=rng(seed,'activity').lognormal(0,.62,len(a)),spread=r.uniform(.5,4,len(a)),
        weekday=r.integers(0,7,len(a)),frequency=r.choice([7,14,28],len(a)),
        transfer=r.uniform(.2,.75,len(a)),repeat=r.uniform(.2,.95,len(a)),large=r.uniform(.005,.1,len(a))))

def slots(stage,seed,role,pr):
    n=P[stage]['accounts']
    ids=pr.account.to_numpy()
    if role=='update':
        ids=ids[n:]
        total=len(ids)*20
        lo,hi=120,180
    else:
        ids=ids[:n] if role=='comparison' else ids[:n][pr.env[:n]!='unseen_account']
        if role=='warmup':
            total=len(ids)*6
            lo,hi=-30,0
        else:
            i=P['roles'].index(role)
            total=P[stage]['n'][i]
            lo,hi=P['days'][i:i+2]
    weights=pr.activity.to_numpy()[ids]
    counts=(np.full(len(ids),6) if role=='warmup' else
            1+rng(seed,role,'count').multinomial(total-len(ids),weights/weights.sum()))
    account=np.repeat(ids,counts)
    start=np.repeat(counts.cumsum()-counts,counts)
    rank=np.arange(total)-start
    size=np.repeat(counts,counts)
    width=np.repeat(rng(seed,role,'block').integers(4,12,len(ids)),counts)
    length=np.minimum(width,size-rank//width*width)
    pos=rank%width
    origin=np.repeat(rng(seed,role,'start').uniform(0,.12,len(ids)),counts)
    gaps=rng(seed,role,'gap').exponential(size=total)
    times=np.cumsum(gaps)
    rel=times-np.r_[0,times][start]
    duration=np.repeat(np.add.reduceat(gaps,counts.cumsum()-counts)+1,counts)
    frac=origin+(1-origin)*rel/duration
    return pd.DataFrame(dict(account=account,rank=rank,size=size,length=length,pos=pos,
        first=pos==0,last=pos==length-1,frac=frac,lo=lo,hi=hi,role=role))

def labels(seed,role,n,rate):
    y=np.zeros(n,dtype=np.int8)
    y[rng(seed,role,'labels').permutation(n)[:round(rate*n)]]=1
    return y

def histories(d):
    t=d.time.to_numpy()
    offsets=d.account.to_numpy(dtype='int64')*500*DAY
    v=t+offsets
    assert (np.diff(v)>0).all()
    return {w:np.arange(len(d))-np.searchsorted(v,v-w*60) for w in P['windows_minutes']}

def order(d):
    d=d.sort_values(['account','time','rank']).reset_index(drop=True)
    # Exact-second collisions get distinct subsecond timestamps, never later days.
    d['tick']=d.groupby(['account','time']).cumcount()
    assert d['tick'].max()<1000
    d['time']=d.time+d.tick/1000
    d['hour']=(d.time%DAY//3600).astype(int)
    d['age']=(d.time-d.groupby('account').time.transform('min'))/DAY
    d['prior7']=histories(d)[10080]
    return d
