from pathlib import Path
import json,hashlib,zipfile,csv,sys
from importlib.metadata import version
p=Path('../phase3')
def sha(f):
    with f.open('rb') as s: return hashlib.file_digest(s,'sha256').hexdigest()
z=next((p/'exports').glob('*.zip'))
assert __debug__ and sha(z)=='f27ef92594ded7ee079db082d5a9e8a2c6a86f54b6a3869b16d03ace8bb98f23'
with zipfile.ZipFile(z) as archive:
    assert archive.testzip() is None
    for line in archive.read('exports/manifest.sha256').decode().splitlines():
        h,k=line.split('  ',1)
        assert sha(p/k)==h and hashlib.sha256(archive.read(k)).hexdigest()==h,k
files=list(csv.DictReader((p/'results/verified_files.csv').open(encoding='utf-8-sig')))
assert len(files)==82 and all(sha(p/r['path'])==r['sha256'] for r in files)
v=Path.home()/'FINK_FDS_Research/FINK_FDS_V2'
spec=json.loads((v/'config/model_config.json').read_text(encoding='utf8'))['models']['tuned_6']
assert spec['detection_threshold_matched_v1']==.6927625927972455
import pyarrow.parquet as pq
schema={}
for file in [p/'data/development/G1_82031.parquet',p/'data/development/base/transactions.parquet']:
    schema[file.name]=pq.ParquetFile(file).schema_arrow.names
    assert 'processed_at' not in schema[file.name] and 'status' not in schema[file.name]
Path('config/source.json').write_text(json.dumps(dict(spec=spec,sha=sha(z),schema=schema,
    python=sys.version,packages={k:version(k) for k in ['numpy','pandas','lightgbm','scikit-learn','pyarrow','matplotlib']}),indent=2))
print('PASS 82',spec['parameters'],schema)
