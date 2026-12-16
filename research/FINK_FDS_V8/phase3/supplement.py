from scripts.load import *
from generators.g2_generator import make_role,profiles,order
from generators.g1_generator import generate as g1
from generators import g2_generator as g2
from scripts.quality import raw,features
from generators.feedback_engine import feedback,confirmed_history

seed=82031
d=primary()
pr=profiles(5000,seed)
# Isolate behavior-change modules; don't change base identities or event draws.
normal=pr.env.isin(['normal_shift','long_shift','one_off_high'])
pr.loc[normal,'env']='future'
from generators import scenario_engine as engine
original_intervene=g2.intervene
def paired_intervene(frame,s,role,rate):
    fixed=d.loc[d.role=='comparison'].set_index('request').target
    sequence=frame.sort_values(['account','time','rank']).request
    old=engine.labels
    engine.labels=lambda *args:fixed.loc[sequence].to_numpy()
    try:
        return original_intervene(frame,s,role,rate)
    finally:
        engine.labels=old
g2.intervene=paired_intervene
pair=order(make_role('main',seed,'comparison',.01,pr))
g2.intervene=original_intervene
m=d.env.isin(['normal_shift','long_shift','one_off_high'])&(d.role=='comparison')
pair=pair[pair.account.isin(pr.account[normal])].copy()
assert set(pair.request)==set(d.request[m])
assert np.array_equal(d[m].set_index('request').target.sort_index(),pair.set_index('request').target.sort_index())
pair[raw+['target','scenario']].sort_values(['account','time']).to_parquet('data/validation/paired_no_change.parquet',index=False)
# Observational checks for near template matches (post-hoc, not a tuning rule).
d['typical']=d.groupby('account').amount.transform(lambda z:z.expanding().median().shift())
relative=d.amount/d.typical
near=(d.amount>=15000000)&d.hour.between(0,6)&d.recipient_prior.eq(0)
q=d.role!='comparison'
rows=[]
for role,g in d.groupby('role'):
    ix=g.index
    rows.append(dict(role=role,n=len(g),near=near[ix].sum(),near_positive=(near[ix]&g.target.eq(1)).sum(),
        near_relative15=(near[ix]&(relative[ix]>=15)).sum(),unknown=(near[ix]&relative[ix].isna()).sum(),
        new_payee=(g.recipient_prior==0).sum()))
pd.DataFrame(rows).to_csv('results/near_cases.csv',index=False)
# Independently inspect shifts using first and second half of each role.
rows=[]
for role,g in d.groupby('role'):
    mid=(g.time.max()+g.time.min())/2
    old=g[g.time<mid].groupby('account')
    new=g[g.time>=mid].groupby('account')
    def clock(t):return np.exp(2j*np.pi*t.hour/24).groupby(t.account).mean()
    u,v=clock(g[g.time<mid]),clock(g[g.time>=mid])
    change=pd.Series(np.abs(np.angle(v/u))*12/np.pi,index=(v/u).index)
    cond=(new.amount.median()/old.amount.median()>=4)&(change>=8)&(new.size()>=5)&(old.size()>=5)
    rows.append(dict(role=role,similar_sustained_shift=cond.sum(),accounts=g.account.nunique()))
pd.DataFrame(rows).to_csv('results/near_shift.csv',index=False)
# Chronological membership at each update, without storing future snapshots.
d.loc[d.role.isin(['fit','update'])&d.available.notna(),['request','time','available','state','role']].sort_values(
    'available').to_parquet('metadata/retrain_index.parquet',index=False)
# A5 targets are never visible before availability, even in delayed replay.
special=d[(d.scenario=='N2')&(d.amount==20000000)&(d.base==50000)]
for _,g in d[d.account.isin(special.account)].groupby('account'):
    known=g.loc[(g.state=='normal')&(g.amount>5000000),'available'].dropna().sort_values().values
    assert np.array_equal(g.normal_high_count,np.searchsorted(known,g.time.values,side='left'))
# Counterfactual G1 opportunity control: change only label stream, disable intervention.
from generators import g1_generator as one
original=one.labels
def neutral(s,role,n,rate):
    return np.zeros(n,dtype='int8')
one.labels=neutral
p=g1('pilot',42)
one.labels=original
r=pd.read_parquet('data/pilot/G1_42.parquet')
assert p[['account','rank','time','request','length','pos']].equals(
    r[['account','rank','time','request','length','pos']])
# The observation digest must be invariant to the unused label stream.
def neutral_digest(s):
    labels=original(s,'fit',len(p),.1)
    return hashlib.sha256(pd.util.hash_pandas_object(p[raw]).values.tobytes()).hexdigest(),labels
h,a=neutral_digest(42)
h2,b=neutral_digest(77)
assert h==h2 and not np.array_equal(a,b)
print('paired',len(pair),'high-confirmation accounts',len(special),'neutral',h)
print(pd.read_csv('results/near_cases.csv').to_string(index=False))
print(pd.read_csv('results/near_shift.csv').to_string(index=False))
