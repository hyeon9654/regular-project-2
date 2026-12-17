"""Follow-up checks on the same internal split, no validation labels."""
from common import *
check(source)
a=read('train')
t=a.created_at.sort_values().iloc[168000]
d=sample(a[a.created_at<t],42000,10)
h=a[a.created_at>=t].copy()
d['constant']=0
h['constant']=0
for key,extra,weight,scale in [
    ('constant',['constant'],None,1.3),
    ('ML04_low_amount',[],np.where((d.target==1)&(d.amount<=d.amount.median()),1.6,1),1),
    ('ML05_large_normal',[],np.where((d.target==0)&(d.amount>d.amount.quantile(.95)),1.6,1),1),
    ('ML10_clock',[],d.hour.map(d.hour.value_counts(normalize=True)).pow(-.5),1),
    ('ML13_plain',['transaction_hour_deviation']+patterns,None,1),
    ('ML13_pair',['transaction_hour_deviation'],d.time_rarity,1)]:
    if isinstance(weight,pd.Series):
        weight=(weight/weight.mean()).clip(.6,1.6)
    models[key]=fit(key,d,extra,weight,scale)
    assess(key,h,'internal')
pd.DataFrame(rows).to_csv(out/'controls.csv',index=False)
pd.DataFrame(groups).to_csv(out/'control_segments.csv',index=False)
print(pd.DataFrame(rows)[['name','ap','fp','fn','matched_fpr']])
