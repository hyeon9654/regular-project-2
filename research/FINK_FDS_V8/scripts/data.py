import sys, json, hashlib
from pathlib import Path
import numpy as np
import pandas as pd
import lightgbm as lgb
from sklearn import metrics as m

home=Path(__file__).resolve().parents[1]
repo=home.parents[1]
out=home/'results'
v7=home.parent/'FINK_FDS_V7/results'
root=Path.home()/'FINK_FDS_Research'
v2=root/'FINK_FDS_V2'
v3=root/'FINK_FDS_V3'
source=v3/'data/personal_features.parquet'
legacy=root/'backup/V1/data/fds_prepared.parquet'
manifest=root/'FINK_FDS_Followup_20261211_v1/validation_manifest.csv'
novel=root/'FINK_FDS_V5/phase2_20261211/data/NOVEL-613_features.parquet'
dl=root.parent/'Downloads/FINK_FT_V1_DL46_Backup_20261211_233952.zip'
cfg=v2/'config/model_config.json'
spec=json.loads(cfg.read_text(encoding='utf8'))['models']['tuned_6']
cut=spec['detection_threshold_matched_v1']
base=spec['features']
sys.path.insert(0,str(repo/'ai-server'))
assert __debug__ and spec['parameters']['scale_pos_weight']==1.3 and spec['parameters']['random_state']==42


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream,'sha256').hexdigest()


def save(name,rows):
    pd.DataFrame(rows).to_csv(out/(name+'.csv'),index=False,encoding='utf-8-sig')


def model(path):
    return lgb.Booster(model_str=path.read_text(encoding='utf8'))


def load():
    hashes=json.loads((v7/'contract.json').read_text())['hashes']
    for path in [source,manifest,novel]:
        assert digest(path)==hashes[path.name]
    raw=pd.read_parquet(legacy,filters=[('split','in',['warmup','train','validation'])])
    raw.index=raw.pop('request_id').astype(str)
    raw['account_id']=raw.account_id.astype(str)
    raw['to_account_no']=raw.to_account_no.replace('',pd.NA)
    assert raw.index.is_unique and len(raw)==314600
    frames=[]
    for split,count,pos in [('train',210000,21000),('validation',45000,450)]:
        d=pd.read_parquet(source,filters=[('split','=',split)])
        assert d.index.is_unique and len(d)==count and d.target.sum()==pos
        r=raw.loc[d.index]
        for k in ['target','amount','request_type','created_at','split']:
            np.testing.assert_array_equal(d[k],r[k])
        d['account']=r.account_id
        d['hour']=d.created_at.dt.hour
        d['type_share']=d.same_type_count_7d/d.request_count_7d.clip(lower=1)
        frames.append(d)
    a,b=frames
    assert a.index.intersection(b.index).empty and a.created_at.max()<b.created_at.min()
    ids=pd.read_csv(manifest,dtype={'request_id':str},index_col=0)
    assert ids.index.is_unique and len(ids)==len(b)
    for k in ids:
        np.testing.assert_array_equal(b.loc[ids.index,k],ids[k])
    return raw,a,b
