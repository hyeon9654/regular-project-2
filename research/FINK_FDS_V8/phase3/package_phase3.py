"""Package only Phase 3. Never replace an existing archive."""
from pathlib import Path
import sys,hashlib,json,zipfile,re
from PIL import Image

assert __debug__
base=Path(__file__).resolve().parent
assert Path.cwd()==base
out=Path('exports')
out.mkdir(exist_ok=True)
archive=out/'FINK_FDS_V8_Phase3_P3.2.zip'
stamp=archive.with_suffix('.zip.sha256')
manifest=out/'manifest.sha256'
proof=out/'verification.json'
def digest(p):
    with p.open('rb') as f:
        return hashlib.file_digest(f,'sha256').hexdigest()
old=json.loads(Path('metadata/recovered.json').read_text())
assert all(digest(Path(k))==v for k,v in old.items())
required={'README.md','CONTRACT.md','research_status.json','metadata/recovered.json','results/verified_files.csv',
          'data/long/features.parquet','data/F8/transactions.parquet','data/validation/transactions.parquet',
          'tests/verify.py','recovery.py','rare.py','validation.py','config/P3.2.lock','generators/g2_generator.py'}
required.update('reports/'+s+'.md' for s in ['generator_implementation','structure_independence_report',
 'behavior_profile_report','scenario_coverage_report','feedback_simulation_report','data_quality_report',
 'leakage_audit_report','validation_freeze_report','reproducibility_report','final_phase3_report'])
files={p.as_posix():digest(p) for p in sorted(Path('.').rglob('*')) if p.is_file() and p.parts[0]!='exports' and '__pycache__' not in p.parts}
assert required<=files.keys()
assert len([k for k in files if k.startswith('data/') and k.endswith('.parquet')])==82
images=list(Path('figures').glob('*.png'))
assert len(images)==23
for p in images:
    with Image.open(p) as im: im.verify()
for p in [Path('README.md'),*Path('reports').glob('*.md')]:
    for link in re.findall(r'\]\(([^)]+)\)',p.read_text(encoding='utf-8-sig')):
        if link.startswith('exports/') or link.startswith('../../'):continue
        assert (p.parent/link).exists(),link
content=''.join(v+'  '+k+'\n' for k,v in files.items())
if '--verify' not in sys.argv:
    if not manifest.exists(): manifest.open('x',encoding='utf8',newline='').write(content)
    assert manifest.read_text(encoding='utf8')==content
    with zipfile.ZipFile(archive,'x',compression=zipfile.ZIP_DEFLATED,compresslevel=3) as z:
        for path in [*files,manifest]: z.write(path)
    stamp.open('x').write(digest(archive)+'  '+archive.name+'\n')
assert stamp.read_text().split()[0]==digest(archive)
files[manifest.as_posix()]=digest(manifest)
with zipfile.ZipFile(archive) as z:
    assert z.testzip() is None
    assert len(z.namelist())==len(files) and set(z.namelist())==set(files)
    assert z.read(manifest.as_posix()).decode()==content
    for k,v in files.items():
        assert hashlib.sha256(z.read(k)).hexdigest()==v,k
report=dict(status='PASS',sha256=digest(archive),bytes=archive.stat().st_size,entries=len(files),
            crc='PASS',entry_sha256='PASS',required=len(required),preserved=len(old),figures=len(images),data_parquet=82)
if not proof.exists(): proof.open('x').write(json.dumps(report,indent=2))
assert json.loads(proof.read_text())==report
print(report)
