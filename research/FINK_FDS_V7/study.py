from common import *
check(source)
check(manifest)
a,b = read('train'),read('validation')
assert a.index.intersection(b.index).empty and a.created_at.max()<b.created_at.min()
a['account'] = accounts(a)
b['account'] = accounts(b)
boundary = a.created_at.sort_values().iloc[168000]
pool,hold = a[a.created_at<boundary],a[a.created_at>=boundary]
small = sample(pool,42000,10)
print('split',boundary,len(pool),len(hold),hold.target.mean())
pilot('control')
for key in clock:
    pilot('ML02_'+key,[key])
pilot('ML02_cycle',clock[2:4])
pilot('ML02_all',clock)
for key in patterns:
    pilot('ML03_'+key,[key])
pilot('ML03_all',patterns)
save()
print('pilot',choose('ML02'),choose('ML03'))
models['saved'] = (lgb.Booster(model_file=str(v2/spec['path'])),None)
p = assess('saved',b,'legacy')
assert rows[-1]['tp']==409 and rows[-1]['fp']==1260
# Intersection across ML pilots, distinct from historical multi-family errors.
alerts = np.vstack([score(model,b)[0]>=cut for model,_ in models.values()])
err = b.assign(amount_bin=pd.cut(b.amount,[-np.inf,100000,1000000,5000000,np.inf]),
               missed=(~alerts.any(axis=0)) & (b.target==1),
               false_alarm=alerts.all(axis=0) & (b.target==0),
               fn=(p<cut)&(b.target==1),fp=(p>=cut)&(b.target==0))
for k in ['request_type','hour','amount_bin','account']:
    tab = err.groupby(k,observed=True).agg(n=('target','size'),positive=('target','sum'),
        fn=('fn','sum'),fp=('fp','sum'),common_fn=('missed','sum'),common_fp=('false_alarm','sum'))
    if k=='account':
        tab=tab.value_counts().rename('accounts').reset_index()
    tab.to_csv(out/('errors_'+k+'.csv'))
err.groupby('target')[base[:3:2]+patterns+clock].quantile([.25,.5,.75]).to_csv(out/'overlap.csv')
for rate in [1,3,5,10,20]:
    key='ML06_'+str(rate)
    models[key]=fit(key,sample(a,105000,rate))
    assess(key,b,'legacy')
save()
for rate in [1,3,5,10,15,20]:
    subset=sample(b,2200,rate)
    for key in ['saved']+[k for k in models if k.startswith('ML06')]:
        assess(key,subset,'mix_'+str(rate))
save()
print('ratios complete')
weights = {}
for scale in [1,1.15,1.6,2]:
    key=('ML12_cost_' if scale==2 else 'ML09_class_')+str(scale)
    weights[key]=(None,scale)
for key,values in [('ML10_account',1/np.sqrt(1+small.history_count)),
                   ('ML10_hour',small.time_rarity),('ML11_type',small.request_type.astype(str)),
                   ('ML11_amount',np.log1p(small.amount))]:
    if key.endswith('type'):
        values=values.map(values.value_counts()**(-.5))
    weights[key]=((values/values.mean()).clip(.6,1.6),1)
weights['ML10_pair']=((weights['ML10_account'][0]+weights['ML10_hour'][0])/2,1)
for key,(w,s) in weights.items():
    pilot(key,w=w,scale=s)
winner=choose(('ML09','ML10','ML11','ML12'))
extra=list(dict.fromkeys(f for prefix in ['ML02','ML03'] if choose(prefix)
                         for f in models[choose(prefix)][0].feature_name()[20:]))
w,s=weights.get(winner,(None,1))
if extra:
    pilot('ML13_combo',extra,w,s)
save()
print('candidate',winner,extra,choose('ML13'))

