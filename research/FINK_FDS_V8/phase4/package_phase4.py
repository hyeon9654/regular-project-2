from pathlib import Path
import re,hashlib,json,sys,zipfile
from PIL import Image
def digest(p):
    with p.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
out=Path('exports')
out.mkdir(exist_ok=True)
z=out/'FINK_FDS_V8_Phase4.zip'
check=out/(z.name+'.sha256')
manifest=out/'manifest.sha256'
need=set('README.md CONTRACT.md research_status.json config/source.json config/model_inputs.json config/dl_fit.json config/dataset.json config/protocol.md config/selection.json config/frozen.json data/long.parquet data/base.parquet data/splits.parquet data/pilot_scores.parquet features/compute.py profiles/run.py tests/verify4.py train.py guard.py prepare.py evaluation.py reports/figures.md results/tune.csv results/pilot.csv results/bootstrap.csv results/oneoff.csv results/perturbation.csv results/cross_seeds.csv logs/guard2.log logs/summary2.log package_phase4.py'.split())
need.update('reports/'+s+'.md' for s in ["baseline_report","long_history_comparison","amount_feature_report","time_feature_report","frequency_feature_report","recipient_feature_report","adaptive_profile_comparison","oneoff_high_amount_report","behavior_drift_report","profile_contamination_report","feedback_effect_report","ablation_study","evaluation_protocol","reproducibility_report","final_phase4_report"])
need.update('figures/%02d.png'%i for i in range(1,25))
build=sys.argv[1:]==[]
assert build or sys.argv[1:]==['--verify']
if build:
    assert not z.exists()
    files=sorted(p.as_posix() for p in Path('.').rglob('*') if p.is_file() and p.parts[0]!='exports' and '__pycache__' not in p.parts)
    assert need<=set(files),need-set(files)
    for file in files:
        p=Path(file)
        if p.suffix=='.png':
            with Image.open(p) as im: im.verify()
        if p.suffix=='.md':
            for link in re.findall(r'\]\(([^)]+)\)',p.read_text(encoding='utf-8-sig')):
                assert (p.parent/link).exists(),(p,link)
    manifest.write_text(''.join(digest(Path(f))+'  '+f+'\n' for f in files),encoding='utf8')
    with zipfile.ZipFile(z,'x',zipfile.ZIP_DEFLATED,compresslevel=1) as a:
        for f in files+[manifest.as_posix()]: a.write(f)
    check.write_text(digest(z)+'  '+z.name+'\n')
sha=digest(z)
assert sha==check.read_text().split()[0]
with zipfile.ZipFile(z) as a:
    assert a.testzip() is None
    assert a.read(manifest.as_posix())==manifest.read_bytes()
    expected={line[66:]:line[:64] for line in manifest.read_text(encoding='utf8').splitlines()}
    assert need<=expected.keys()
    assert len(a.namelist())==len(expected)+1 and len(set(a.namelist()))==len(a.namelist())
    for k,h in expected.items():
        with a.open(k) as f:assert hashlib.file_digest(f,'sha256').hexdigest()==h,k
        if build:assert digest(Path(k))==h,k
    models=sum(k.startswith('models/') and k.endswith('.txt') for k in expected)
    figures=sum(k.endswith('.png') for k in expected)
    assert models==141 and figures==24
    result=dict(status='PASS',sha256=sha,bytes=z.stat().st_size,entries=len(a.namelist()),required=len(need),crc='PASS',manifest='PASS',figures=figures,models=models)
    if build:(out/'verification.json').write_text(json.dumps(result,indent=2))
    else:assert result==json.loads((out/'verification.json').read_text())
    print(result)
