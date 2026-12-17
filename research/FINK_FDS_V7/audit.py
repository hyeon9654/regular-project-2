from pathlib import Path
import json, hashlib, time, sys
import pandas as pd
import numpy as np
import lightgbm as lgb
import sklearn.metrics as m

root = Path.home() / 'FINK_FDS_Research'
out = Path(__file__).parent / 'results'
out.mkdir(exist_ok=True)
v2 = root / 'FINK_FDS_V2'
phase = root / 'FINK_FDS_V5/phase2_20261211/data'
spec = json.loads((v2/'config/model_config.json').read_text(encoding='utf8'))['models']['tuned_6']
base = spec['features']
cut = spec['detection_threshold_matched_v1']
params = dict(spec['parameters'], n_jobs=3)
hashes = json.loads((root/'FINK_FDS_Fundamental_Audit/checkpoints/inputs.json').read_text())
source = root/'FINK_FDS_V3/data/personal_features.parquet'
manifest = root/'FINK_FDS_Followup_20261211_v1/validation_manifest.csv'
novel = phase/'NOVEL-613_features.parquet'


def check(path):
    assert hashlib.sha256(path.read_bytes()).hexdigest() == hashes[path.name]


def features(d):
    h = d.created_at.dt.hour
    d['hour'] = h
    d['minute'] = d.created_at.dt.minute
    d['band'] = h // 3
    d['week_hour'] = d.created_at.dt.weekday * 24 + h
    d['type_hour'] = d.request_type.cat.codes.astype(int) * 24 + h
    d['type_share'] = d.same_type_count_7d / d.request_count_7d.clip(lower=1)
    return d


def read(split, path=source):
    return features(pd.read_parquet(path, filters=[('split', '=', split)]))


def threshold(y, p):
    positives = p[np.asarray(y) == 1]
    return np.sort(positives)[-int(np.ceil(len(positives)*409/450))]


def metrics(y, p, t):
    tn, fp, fn, tp = m.confusion_matrix(y, p >= t, labels=[0, 1]).ravel()
    row = dict(n=len(y), threshold=t, tp=tp, fp=fp, fn=fn, tn=tn,
               recall=tp/(tp+fn) if tp+fn else None, fnr=fn/(tp+fn) if tp+fn else None,
               precision=tp/(tp+fp) if tp+fp else None, fpr=fp/(fp+tn) if fp+tn else None,
               f1=2*tp/(2*tp+fp+fn) if tp+fp+fn else None)
    if tp+fn and tn+fp:
        precision, recall, _ = m.precision_recall_curve(y, p)
        same = threshold(y, p)
        row.update(ap=m.average_precision_score(y, p), pr_auc=m.auc(recall, precision),
                   roc_auc=m.roc_auc_score(y, p), matched_cut=same,
                   matched_tp=int(((p >= same) & (y == 1)).sum()),
                   matched_fpr=(p[y == 0] >= same).mean())
    return row


def fit(name, d, extra=(), weights=None, scale=1.3, seed=42):
    config = dict(params, scale_pos_weight=scale, random_state=seed)
    start = time.perf_counter()
    model = lgb.LGBMClassifier(**config).fit(d[base+list(extra)], d.target,
        categorical_feature=['request_type'], sample_weight=weights).booster_
    elapsed = time.perf_counter()-start
    (out/(name+'.txt')).write_bytes(model.model_to_string().encode())
    return model, elapsed


def score(model, d):
    start = time.perf_counter()
    p = model.predict(d[model.feature_name()], num_threads=3)
    return p, len(d)/(time.perf_counter()-start)


if __name__ == '__main__':
    check(source)
    check(manifest)
    a, b = read('train'), read('validation')
    assert a.index.is_unique and b.index.is_unique and a.index.intersection(b.index).empty
    assert a.created_at.max() < b.created_at.min()
    assert (len(a), a.target.sum(), len(b), b.target.sum()) == (210000,21000,45000,450)
    ref = pd.read_csv(manifest,index_col='request_id',dtype={'request_id':str})
    assert ref.index.is_unique and len(ref)==len(b)
    b=b.loc[ref.index]
    for k in ref:
        np.testing.assert_array_equal(b[k], ref[k])
    path = v2/spec['path']
    assert path.read_bytes() == (Path('ai-server/models/FINK_FDS_V2')/spec['path']).read_bytes()
    model = lgb.Booster(model_file=str(path))
    p, speed = score(model,b)
    row = metrics(b.target.to_numpy(),p,cut)
    print(row,flush=True)
    assert [row[k] for k in ['tp','fn','fp','tn']] == [409,41,1260,43290]
    assert abs(row['ap']-.29151295638986163)<1e-12
    trained, elapsed = fit('ML01_refit',a)
    diff = abs(score(trained,b)[0]-p).max()
    print('max delta',diff)
    pd.DataFrame([dict(row, rows_s=speed, model_bytes=path.stat().st_size,
                       refit_seconds=elapsed, max_delta=diff)]).to_csv(out/'ML01.csv',index=False)
    info = dict(spec=spec, hashes={k:v for k,v in hashes.items() if k.endswith(('csv','parquet'))},
                model_sha256=hashlib.sha256(path.read_bytes()).hexdigest(),
                python=sys.version, packages={x.__name__:x.__version__ for x in
                [pd,np,lgb,sys.modules['sklearn']]}, threads=3, id_overlap=0,
                train_end=str(a.created_at.max()), valid_start=str(b.created_at.min()))
    (out/'contract.json').write_text(json.dumps(info,indent=2))


