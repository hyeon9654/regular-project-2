from pathlib import Path
import numpy as np
import pandas as pd
import hashlib,json,time,sys
P=Path('../phase3/data')
S=json.loads(Path('config/source.json').read_text())['spec']
CUT=S['detection_threshold_matched_v1']
D=86400
SEEDS=[42,77,202]
TYPES=['입금','출금','이체']
def save(name,rows):
    pd.DataFrame(rows).to_csv('results/'+name+'.csv',index=False,encoding='utf-8-sig')
def sha(p):
    with Path(p).open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def readfolder(folder,roles=None):
    s=pd.read_parquet(folder/'split.parquet',filters=[('role','in',roles)] if roles else None)
    # The validation table shares parquet files. Keep only calibration keys in memory.
    def part(name,cols):
        return pd.read_parquet(folder/(name+'.parquet'),columns=['request']+cols,
            filters=[('request','in',s.request.tolist())] if roles else None)
    return s.merge(part('transactions',['time','amount','kind','recipient']),validate='1:1').merge(
        part('audit',['target','scenario','drift','phase','change_at']),validate='1:1').merge(
        part('feedback',['state','available','appealed']),validate='1:1')

def load(branch):
    if branch=='g1':
        d=pd.read_parquet(P/'development/G1_82031.parquet',columns=['role','request','account','time','amount','kind','recipient','target'],filters=[('role','in',['fit','tune','warmup'])])
    elif branch.startswith('pilot'):
        d=readfolder(P/('pilot/G2_'+branch[5:]))
        d=d[d.role!='update']
    elif branch in ('stress','F8'):
        folder=P/branch
        d=pd.read_parquet(folder/'transactions.parquet').merge(pd.read_parquet(folder/'audit.parquet'),validate='1:1')
        if branch=='stress':
            d=d.merge(pd.read_parquet(folder/'feedback.parquet')[['request','available','state','appealed']],how='left',validate='1:1')
            d['role']=np.where(d.step==15,'anchor','context')
        else:d['scenario']='F8'
    else:
        parts=[readfolder(P/'warmup'),readfolder(P/'development/base',['fit','tune'])]
        if branch=='long' or branch=='base':
            parts.append(readfolder(P/'validation',['calibration']))
        if branch!='base':
            e=pd.read_parquet(P/'long/prehistory.parquet')
            if branch=='thin':e=e[e.groupby('account').cumcount()%4==0]
            if branch=='recent':e=e[e.time>=-90*D]
            if branch=='old':e=e[e.time<-180*D]
            parts.append(e.assign(role='extended'))
        d=pd.concat(parts,ignore_index=True)
    d=d.sort_values(['account','time']).reset_index(drop=True)
    for col in ['state','available','scenario','env','phase','drift','change_at','appealed']:
        if col not in d:d[col]=np.nan
    assert d.request.is_unique and not d.duplicated(['account','time']).any()
    if branch in ['base','long']:
        assert (d.role=='fit').sum()==100000 and (d.role=='tune').sum()==20000 and (d.role=='calibration').sum()==30000
    return d
def targets(d,branch):
    if branch.startswith('pilot'):return d.role.eq('comparison')
    if branch in ['stress','F8']:return pd.Series(True,index=d.index)
    return d.role.isin(['fit','tune','calibration'])
def path(branch):return Path('data')/(branch+'.parquet')
def meta(branch):return pd.read_parquet('data/'+branch+'_keys.parquet')
