import math
from credit_ai import inference
from credit_ai.features import FEATURES

def test_individual_contribution_uses_scaled_customer_feature_not_raw_coefficient(monkeypatch):
    f={k:5. for k in FEATURES};f['observed_days']=90
    monkeypatch.setattr(inference,'extract',lambda *a:f)
    monkeypatch.setattr(inference,'load_model',lambda:({'version':'test-only','selected':'logistic','threshold':.4},{'medians':[0.]*26},
        {'mean':[1.]*26,'scale':[2.]*26,'coef':[3.]+[0.]*25,'intercept':0.}))
    result=inference.analyze('test','2026-01-01','2027-01-01',[],False)
    assert result['risk_factors'][0]['contribution']==6.
    assert abs(result['score']-1/(1+math.exp(-6)))<1e-12
