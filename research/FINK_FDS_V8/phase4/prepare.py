from features.compute import *
import pyarrow as pa,pyarrow.parquet as pq
def prepare(branch):
    d=load(branch)
    selected=targets(d,branch)
    start=time.perf_counter()
    writer=None
    for x in compute(d,selected,brief=branch in ['g1','recent','old','thin']):
        table=pa.Table.from_pandas(x,preserve_index=False)
        if writer is None:writer=pq.ParquetWriter(path(branch),table.schema,compression='zstd')
        writer.write_table(table)
    writer.close()
    labels=d.loc[selected,['request','role','target','env','scenario','drift','phase','change_at','account','time','amount','available','state','appealed']]
    labels.to_parquet('data/'+branch+'_keys.parquet',index=False)
    np.testing.assert_array_equal(labels.request,pd.read_parquet(path(branch),columns=['request']).request)
    elapsed=time.perf_counter()-start
    info=dict(branch=branch,n=len(labels),seconds=elapsed,bytes=path(branch).stat().st_size,
        us_row=1e6*elapsed/len(labels),sha=sha(path(branch)),key_hash=sha(Path('data/'+branch+'_keys.parquet')))
    Path('logs/'+branch+'.json').write_text(json.dumps(info))
    print(info)
if __name__=='__main__':
    for branch in sys.argv[1:]:prepare(branch)
