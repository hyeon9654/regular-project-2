import hashlib
import json
import re
from pathlib import Path

root = Path(__file__).resolve().parent
def read(key):
    return json.loads((root/"config"/(key+".json")).read_text(encoding="utf-8-sig"))

g, v, p, h = map(read, ["generators","validation","profile","history"])
assert __debug__ and g["revision"] == v["revision"] == p["revision"] == "P2.1"
assert v["frozen_rules"] and not v["materialized"] and v["independent_test"]=="forbidden"
assert not set(g["hidden"]) & set(g["visible_current"]+g["join_only"])
assert len(set(v["environments"])) == 9
seeds = v["account_seeds"][:]
end = 0
for role in ["fit","calibration","comparison"]:
    a,b = v["roles"][role]["days"]
    assert a == end and b > a
    end = b
    seeds.extend(v["roles"][role]["seeds"])
assert len(set(seeds)) == len(seeds) == 12 and end == g["controls"]["observation_days"]
assert set(p["methods"]) == {"A"+str(i) for i in range(7)}
assert p["half_life_days"] == [7,14,30,60,90]
for group in h["partitions"].values():
    n = [group["eligible"][w] for w in p["windows"]]
    assert n == sorted(n, reverse=True) and not n[-1]
assert h["partitions"]["train"]["eligible"]["180d"] == 535
assert "member_id" not in h["columns"] and "account_id" in h["columns"]
docs = sorted(root.rglob("*.md"))
assert len(docs)==9
for doc in docs:
    for link in re.findall(r"\]\(([^)]+)\)",doc.read_text(encoding="utf-8-sig")):
        assert (doc.parent/link.split("#")[0]).exists(),link
files=docs+sorted(root.glob("config/*.json"))+[root/"research_status.json"]
lock=root/"contract.sha256"
stamp="".join(hashlib.sha256(path.read_bytes()).hexdigest()+"  "+path.relative_to(root).as_posix()+"\n" for path in files)
if lock.exists():
    assert lock.read_text()==stamp, "Contract changed"
else:
    lock.write_text(stamp)
print("PASS",len(files),"contract files")
