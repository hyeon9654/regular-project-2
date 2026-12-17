from pathlib import Path
import hashlib,json
for seed in (42,77,202):
    for tag in ('G1','G2'):
        assert json.loads(Path(f'results/pilot_{seed}_{tag}_gate.json').read_text())['passed']
    assert Path(f'results/pilot_{seed}_G2_checks.json').is_file()
files=[Path('config/plan.json'),Path('config/registration.md'),Path('config/main.md'),*sorted(Path('generators').glob('*.py')),Path('scripts/structure.py'),Path('scripts/quality.py')]
s=json.dumps({str(f):hashlib.sha256(f.read_bytes()).hexdigest() for f in files},indent=2)
p=Path('config/main.lock')
if p.exists(): assert p.read_text()==s
else: p.write_text(s)
