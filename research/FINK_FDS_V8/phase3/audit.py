from scripts.load import *
from generators.feedback_engine import feedback,confirmed_history
from generators.g2_generator import generate
from scripts.quality import features,raw,inputs
from scripts.structure import diagnose

d=primary()
assert d.request.is_unique and d[raw].notna().all().all()
assert ((d.target==1)==d.scenario.str.startswith('F')).all()
assert set(d.role)==set(P['roles']+['warmup','update'])
summary=[]
for role,g in d.groupby('role'):
    final=g.state.isin(['normal','fraud'])
    summary.append(dict(role=role,n=len(g),positive=g.target.sum(),accounts=g.account.nunique(),
        high_normal=((g.target==0)&(g.amount>5000000)).sum(),low_positive=((g.target==1)&(g.amount<=50000)).sum(),
        pending=(g.state=='pending').sum(),disputed=(g.state=='disputed').sum(),reviewed=g.selected.count(),
        appealed=g.appealed.count(),normal=(g.state=='normal').sum(),fraud=(g.state=='fraud').sum(),
        confirmed_by_end=(g.available<180*DAY).sum(),days=(g.available-g.time).median()/DAY))
pd.DataFrame(summary).to_csv('results/roles.csv',index=False)
# A true chronological diagnostic in addition to the original preassigned slot tests.
d['age']=(d.time-d.groupby('account').time.transform('min'))/DAY
d['size']=d.groupby(['role','account']).request.transform('size')
d['pos']=d.groupby(['role','account']).cumcount()
d['first']=d.pos==0
d['last']=d.pos==d['size']-1
d['prior7']=histories(d)[10080]
diagnose(d,'main',82031,'chronology')
# Rebuild from the public transaction columns alone.
x=features(d[raw].assign(hour=(d.time%DAY//3600).astype(int),age=(d.time-d.groupby('account').time.transform('min'))/DAY))
pd.testing.assert_frame_equal(d[x.columns],x)
for s in (42,77,202,82031):
    path=Path('data/pilot' if s!=82031 else 'data/development')
    g=pd.read_parquet(path/f'G1_{s}.parquet')
    assert g.request.is_unique and g.amount.gt(0).all() and g.time.between(g.lo*DAY,g.hi*DAY,inclusive='left').all()
    assert len(set(g.account[g.role=='comparison'])-set(g.account[g.role=='fit']))==P['main' if s==82031 else 'pilot']['accounts']//5
    if s!=82031:
        pp=path/f'G2_{s}'
        t=pd.read_parquet(pp/'transactions.parquet')
        assert t.request.is_unique and t.notna().all().all()
        assert len(t)==26800
        assert set(pd.read_parquet(pp/'features.parquet').columns)==set(x.columns)
    # Label RNG isolation on the pre-intervention opportunity table.
    from generators.account_profile import slots,profiles,labels
    stage='main' if s==82031 else 'pilot'
    a=profiles(P[stage]['accounts'],s)
    for role in P['roles']:
        o=slots(stage,s,role,a)
        assert not np.array_equal(labels(s,role,len(o),.01),labels(s+11,role,len(o),.01))
        assert o.equals(slots(stage,s,role,a))
# Synthetic delayed branches are isolated, not more independent observations.
t=d[d.env=='delayed_feedback'].copy().reset_index(drop=True)
branches=[]
for delay in [0,1,7,30,None]:
    f=t[['request','time','state','reviewed']].copy()
    f['branch']='never' if delay is None else str(delay)
    f['available']=np.nan if delay is None else np.where(f.state.isin(['normal','fraud']),f.reviewed+901+delay*DAY,np.nan)
    f.loc[f.available.isna(),'state']='pending'
    h=confirmed_history(t,f)
    assert (h.normal_count+h.fraud_count<=t.prior_count).all()
    if delay is None: assert h.normal_count.sum()+h.fraud_count.sum()==0
    branches.append(f.join(h.drop(columns='request')))
pd.concat(branches).to_parquet('data/validation/delay_branches.parquet',index=False)
views=[]
for day in range(120,181):
    z=d[(d.role.isin(['fit','update']))&(d.available<day*DAY)]
    assert (z.time<day*DAY).all() and z.state.isin(['normal','fraud']).all()
    views.append(dict(day=day,total=len(z),normal=(z.state=='normal').sum(),fraud=(z.state=='fraud').sum(),
        recent30=(z.time>=(day-30)*DAY).sum(),recent90=(z.time>=(day-90)*DAY).sum(),
        updates=(z.role=='update').sum()))
pd.DataFrame(views).to_csv('results/retraining.csv',index=False)
# Fixed, input-space signatures independent of hidden labels.
q=d.role.isin(['fit','tune','calibration','update'])
signature=(d.amount>=20000000)&d.hour.between(1,5)&d.recipient_prior.eq(0)
near=(d.amount>=15000000)&d.hour.between(0,6)&d.recipient_prior.eq(0)
sim=[]
for key,mask in [('pre',q),('F5',d.scenario=='F5'),('other_comparison',(d.role=='comparison')&(d.scenario!='F5'))]:
    sim.append(dict(group=key,n=mask.sum(),exact=(mask&signature).sum(),near=(mask&near).sum()))
pd.DataFrame(sim).to_csv('results/similarity.csv',index=False)
# Exact distinct feature vectors and count of comparably high / night events in each label.
mix=[]
for role in P['roles']:
    u=d[d.role==role]
    for name,values in [('amount',np.log10(u.amount).round(1)),('hour',u.hour),('kind',u.kind),
                        ('prior7',u.prior7),('recipient',u.recipient_prior.fillna(-1).clip(upper=3))]:
        tab=pd.crosstab(values,u.target,normalize='columns')
        mix.append(dict(role=role,field=name,overlap=tab.min(axis=1).sum()))
pd.DataFrame(mix).to_csv('results/overlap.csv',index=False)
# Account-level verification of the 20M feedback path.
special=d[(d.scenario=='N2')&(d.base==50000)&(d.amount==20000000)]
assert special.appealed.notna().all() and (special.state=='normal').all()
later=d[d.account.isin(special.account)].merge(special[['account','time','available']],on='account',suffixes=('','_case'))
print('later rows before/after',sum((later.time>later.time_case)&(later.time<=later.available_case)),sum(later.time>later.available_case))
print(pd.DataFrame(summary).to_string(index=False),sim)
print('stream cutoffs',views[0],views[-1])
print('missing 1h',d.gap_s.isna().sum())
print('PASS')
