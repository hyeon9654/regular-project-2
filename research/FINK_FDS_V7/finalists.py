from common import *

check(source)
check(novel)
a,b=read('train'),read('validation')
old=pd.read_csv(out/'scores.csv').set_index('name')
internal=old[old.dataset=='internal']
sel={k:internal.at[k,'extra'].split() for k in [
    'ML02_transaction_hour_deviation','ML03_all','ML13_combo']}
sel['ML10_hour']=[]
sel['control']=[]
models['saved']=(lgb.Booster(model_file=str(v2/spec['path'])),None)


def train(key,d,seed):
    name=key+'_'+str(seed)
    weighted=key in ('ML10_hour','ML13_combo')
    w=(d.time_rarity/d.time_rarity.mean()).clip(.6,1.6) if weighted else None
    models[name]=fit(name,d,sel[key],w,1 if weighted else 1.3,seed)
    return name


for key in sel:
    for seed in [42,77,202]:
        if key!='control' or seed!=42:
            train(key,a,seed)
print('frozen',list(models))
n=read('validation',novel)
n['scenario']=pd.read_parquet(phase/'NOVEL-613_scenarios.parquet').scenario.reindex(n.index)
assert n.scenario.notna().all() and len(n)==22215 and n.target.sum()==519
assert n.request_type.cat.categories.equals(a.request_type.cat.categories)
for name in list(models):
    assess(name,b,'legacy')
    assess(name,n,'NOVEL-613')
    for k in ['hour','amount']:
        # Stress slices preserve original features and labels.
        subset=b[b.hour<6] if k=='hour' else b[b.amount>1000000]
        assess(name,subset,'stress_'+k,False)
accounts_a,accounts_b=accounts(a),accounts(b)
held=accounts_b%5==0
dev=a[accounts_a%5!=0]
assert not set(accounts_a[accounts_a%5!=0]).intersection(accounts_b[held])
for key in sel:
    name=train(key,dev,613)
    assess(name,b[held],'unseen_accounts')
df=pd.DataFrame(rows)
df.to_csv(out/'final.csv',index=False)
pd.DataFrame(groups).to_csv(out/'final_segments.csv',index=False)
focus=df[df.dataset.isin(['legacy','NOVEL-613'])]
print(focus[['name','dataset','tp','fp','ap','matched_fpr']].round(5).to_string(index=False))
fig,axes=plt.subplots(1,2,figsize=(12,5),layout='constrained')
for ax,(label,g) in zip(axes,focus.groupby('dataset')):
    for key,part in g.groupby(g.name.str.replace(r'_\d+$','',regex=True)):
        ax.scatter(part.matched_fpr*100,part.ap,label=key)
    ax.set(title=label,xlabel='FPR (%) at recall >= 409/450',ylabel='AP')
    ax.grid(alpha=.2)
axes[0].legend(fontsize=7)
fig.savefig(out/'comparison.png',dpi=160)
