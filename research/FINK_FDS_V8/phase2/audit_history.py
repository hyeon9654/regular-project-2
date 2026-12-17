"""Read only the development partitions. Never export row identifiers."""
from pathlib import Path
import json
import pandas as pd
import pyarrow.parquet as pq

here = Path(__file__).resolve().parent
path = Path.home() / "FINK_FDS_Research/backup/V1/data/fds_prepared.parquet"
counts = {"warmup":59600, "train":210000, "validation":45000}
data = pd.read_parquet(path, columns=["split","account_id","request_id","created_at"],
                       filters=[("split","in",list(counts))])
assert data.request_id.is_unique and data.notna().all().all()
assert data.split.value_counts().loc[list(counts)].to_dict() == counts
first = data.groupby("account_id").created_at.transform("min")
age = data.created_at-first
windows = ["5min","1h","24h","7d","30d","90d","180d","365d"]
result = dict(columns=pq.ParquetFile(path).schema_arrow.names, rows=len(data),
              accounts=data.account_id.nunique(), start=str(data.created_at.min()),
              end=str(data.created_at.max()), span=str(data.created_at.max()-data.created_at.min()),
              longest_account_span=str(age.max()), partitions={})
for partition in counts:
    ix = data.split == partition
    result["partitions"][partition] = dict(n=int(ix.sum()),accounts=data.loc[ix,"account_id"].nunique(),
        start=str(data.loc[ix,"created_at"].min()),end=str(data.loc[ix,"created_at"].max()),
        eligible={w:int((age[ix]>=pd.Timedelta(w)).sum()) for w in windows})
dest = here/"config/history.json"
if dest.exists():
    assert json.loads(dest.read_text(encoding="utf-8")) == result, "Development input changed"
else:
    dest.write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding="utf-8")
print(json.dumps(result,ensure_ascii=False))
