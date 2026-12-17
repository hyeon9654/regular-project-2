from audit import (pd,np,lgb,out,root,v2,phase,source,manifest,novel,spec,base,check,
                   read,fit,score,metrics,cut)
import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt

rows, groups, models = [], [], {}
clock = 'hour minute hour_sin hour_cos band hour_frequency hour_probability time_rarity transaction_hour_deviation week_hour type_hour'.split()
patterns = 'amount_ratio_median account_amount_std activity_ratio_24h_7d type_share recipient_familiarity recipient_unseen history_sufficient account_amount_percentile'.split()


def assess(name, d, dataset, detail=True):
    model, seconds = models[name]
    p, speed = score(model,d)
    y = d.target.to_numpy()
    row = dict(name=name, dataset=dataset, seconds=seconds, rows_s=speed,
               size=len(model.model_to_string().encode()), extra=' '.join(model.feature_name()[20:]),
               **metrics(y,p,cut))
    rows.append(row)
    if detail:
        for key in ['hour','request_type','scenario']:
            if key in d:
                for value,i in d.groupby(key,observed=True).indices.items():
                    groups.append(dict(name=name,dataset=dataset,key=key,value=value,
                                       **metrics(y[i],p[i],cut)))
    return p


def save():
    pd.DataFrame(rows).to_csv(out/'scores.csv',index=False)
    pd.DataFrame(groups).to_csv(out/'segments.csv',index=False)


def sample(d, n, rate):
    # Nested, without replacement. Keep original order.
    pos = n*rate//100
    idx = d[d.target==1].sample(pos,random_state=42).index.union(
        d[d.target==0].sample(n-pos,random_state=42).index)
    result = d[d.index.isin(idx)]
    assert len(result)==n and result.index.is_unique
    return result


def pilot(name, extra=(), w=None, scale=1.3):
    models[name] = fit(name,small,extra,w,scale)
    assess(name,hold,'internal')


def choose(prefix):
    ref = rows[0]
    ok = [r for r in rows if r['name'].startswith(prefix) and r['dataset']=='internal'
          and r['ap']>ref['ap'] and r['matched_fpr']<ref['matched_fpr']]
    return min(ok,key=lambda r:r['matched_fpr'])['name'] if ok else None


def accounts(d):
    folder = root/'FINK_FDS_V3/data'
    q = pd.read_parquet(folder/'sequence_queries.parquet',columns=['event_position'],
                        filters=[('split','in',['train','validation'])])
    e = pd.read_parquet(folder/'sequence_events.parquet',columns=['account_start','event_time_ns','history_stop'])
    ids=pd.read_csv(manifest.with_name('development_identity.csv'),dtype={'request_id':str})
    assert np.array_equal(ids.event_position,q.event_position)
    q.index=ids.request_id
    z = e.iloc[q.loc[d.index].event_position.to_numpy()]
    assert np.array_equal(z.event_time_ns,d.created_at.array.asi8)
    mask = z.history_stop > z.account_start
    assert (e.event_time_ns.to_numpy()[z.history_stop[mask]-1]<z.event_time_ns[mask]).all()
    return z.account_start.to_numpy()



