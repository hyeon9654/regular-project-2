from generators.account_profile import *
from scripts.quality import features,raw
from generators.feedback_engine import feedback,confirmed_history

def stress():
    rows=[]
    defs=['N'+str(i) for i in range(1,10)]+['F'+str(i) for i in range(1,8)]+['U']
    for j,s in enumerate(defs):
        for i in range(120):
            c=100000+120*j+i
            r=rng(82031,'stress',int(c))
            base=5000000 if s=='N3' else 50000
            for step in range(21):
                day=step*7
                hour=1 if s=='N4' and i%2 else (5 if s=='N4' else 12)
                value=base
                to=c*10+1
                time=day*DAY+hour*3600+int(r.integers(0,60))
                if s=='N9' and step<15: continue
                if s=='N7': value+=max(step-8,0)*12000
                if s=='N8' and step>=15:
                    time=day*DAY+3600
                    value=5000000
                if step==15:
                    if s=='N2': value=20000000 if i%2 else 5000000
                    if s in ['F1','U']: value=5000000
                    if s=='F2': time=day*DAY+3600*(1 if i%2 else 5)
                    if s in ['N6','F3']: time=rows[-1][2]+45
                    if s in ['F4','N5','F5']: to+=1
                    if s=='F5':
                        value=20000000
                        time=day*DAY+3600
                    if s=='F6': value=10000
                    if s=='F7': value=50000
                rows.append((900000000000+c*100+step,c,time,value,'이체',to,s,step,base,int(step==15 and s.startswith('F'))))
    return pd.DataFrame(rows,columns=['request','account','time','amount','kind','recipient','scenario','step','base','target'])

d=stress()
assert d.equals(stress()) and d.request.is_unique and d.notna().all().all()
assert d.groupby('account').time.diff().dropna().gt(0).all() and d.amount.gt(0).all()
d['hour']=d.time%DAY//3600
d['age']=(d.time-d.groupby('account').time.transform('min'))/DAY
x=features(d)
u=d.scenario=='U'
anchor=d.step==15
assert d[anchor].groupby('scenario').size().eq(120).all()
# U branches point to a single shared prefix and row. No duplicate observational rows.
pairs=pd.concat([pd.DataFrame(dict(request=d.request[u&anchor],branch=v,target=v)) for v in [0,1]])
assert pairs.groupby('request').target.nunique().eq(2).all()
f=feedback(d[~u].reset_index(drop=True),82222)
h=confirmed_history(d[~u].reset_index(drop=True),f)
assert (f.available.dropna()>f.transaction[f.available.notna()]).all()
assert x.loc[(d.scenario=='N2')&anchor,'prior_mean'].eq(50000).all()
assert (f.loc[f.request.isin(d.request[(d.scenario=='N2')&anchor&(d.amount==20000000)]),'state']=='normal').all()
dest=Path('data/stress')
dest.mkdir(exist_ok=True)
for name,frame in dict(transactions=d[raw],audit=d[['request','step','scenario','target']].assign(
    target=d.target.mask(u)),features=x,feedback=f,history=h,branches=pairs).items():
    frame.to_parquet(dest/(name+'.parquet'),index=False)
print('stress',len(d),len(d[anchor]),'U branches',len(pairs))
