"""HTTP liveness only. Importing this module never opens a database or starts a worker."""

from fastapi import FastAPI,Depends,HTTPException
from fastapi.responses import JSONResponse
from fastapi.security import HTTPBearer,HTTPAuthorizationCredentials
from pydantic import BaseModel,Field,ConfigDict,model_validator
from datetime import date
from uuid import UUID
import os,secrets
from .inference import load_model,analyze

app = FastAPI(title="Fink Credit AI", docs_url=None, redoc_url=None, openapi_url=None)


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "UP", "service": "credit-ai", "model": "CONFIGURED" if os.getenv('CREDIT_AI_ENABLED')=='true' else "DISABLED", "workers": "EXTERNAL_NOT_MONITORED" if os.getenv('CREDIT_ANALYSIS_REDIS_ENABLED')=='true' else "DISABLED"}

bearer=HTTPBearer(auto_error=False)
def service_auth(value:HTTPAuthorizationCredentials|None=Depends(bearer)):
    expected=os.getenv('CREDIT_AI_SERVICE_TOKEN','')
    if len(expected)<32 or os.getenv('CREDIT_AI_ENABLED')!='true' or os.getenv('CREDIT_AI_LOCAL_DIRECT')!='true':raise HTTPException(503,'ANALYSIS_NOT_CONFIGURED')
    if value is None or not secrets.compare_digest(value.credentials.encode(),expected.encode()):raise HTTPException(401,'UNAUTHORIZED')

class Day(BaseModel):
    model_config=ConfigDict(extra='forbid')
    date:date
    limit:int=Field(ge=500000,le=30000000)
    principal:int=Field(ge=0)
    draw:int|None=Field(default=None,ge=0)
    repay:int|None=Field(default=None,ge=0)
    draw_count:int|None=Field(default=None,ge=0)
    repay_count:int|None=Field(default=None,ge=0)
    cash_in:float|None=Field(default=None,ge=0,allow_inf_nan=False)
    cash_out:float|None=Field(default=None,ge=0,allow_inf_nan=False)
    gross_cash_in:float|None=Field(default=None,ge=0,allow_inf_nan=False)
    gross_cash_out:float|None=Field(default=None,ge=0,allow_inf_nan=False)
    interest_charged:float|None=Field(default=None,ge=0,allow_inf_nan=False)
    interest_paid:float|None=Field(default=None,ge=0,allow_inf_nan=False)
    unpaid_interest:float|None=Field(default=None,ge=0,allow_inf_nan=False)
    overdue:bool|None=None
    @model_validator(mode='after')
    def principal_range(self):
        if self.principal>self.limit:raise ValueError('Principal exceeds limit')
        return self

class AnalysisRequest(BaseModel):
    model_config=ConfigDict(extra='forbid')
    contract_id:UUID
    as_of:date
    maturity:date
    current_overdue:bool
    records:list[Day]=Field(max_length=90)
    context:dict=Field(default_factory=dict)

@app.get('/health/ready')
def ready():
    if os.getenv('CREDIT_AI_LOCAL_DIRECT')!='true' or len(os.getenv('CREDIT_AI_SERVICE_TOKEN',''))<32:return JSONResponse(status_code=503,content={'status':'NOT_READY','redis':'NOT_CONFIGURED','worker':'DISABLED'})
    try:load_model()
    except Exception:return JSONResponse(status_code=503,content={'status':'NOT_READY','model':'UNAVAILABLE','redis':'NOT_CONFIGURED'})
    if os.getenv('CREDIT_ANALYSIS_REDIS_ENABLED')=='true':
        import redis
        try:
            with redis.Redis(host='127.0.0.1',port=16380,socket_connect_timeout=1,socket_timeout=1) as client:client.ping()
            return {'status':'UP','model':'LOADED','redis':'UP','worker':'EXTERNAL_NOT_MONITORED'}
        except Exception:return JSONResponse(status_code=503,content={'status':'NOT_READY','model':'LOADED','redis':'DOWN','worker':'EXTERNAL_NOT_MONITORED'})
    return {'status':'UP','mode':'LOCAL_DIRECT_ONLY','model':'LOADED','redis':'NOT_CONFIGURED','worker':'DISABLED'}

@app.get('/v1/model',dependencies=[Depends(service_auth)])
def model():
    try:return load_model()[0]
    except Exception:raise HTTPException(503,'MODEL_UNAVAILABLE') from None

@app.post('/v1/analyze',dependencies=[Depends(service_auth)])
def analysis(request:AnalysisRequest):
    records=[r.model_dump(mode='json') for r in request.records]
    if any(r['date']>request.as_of.isoformat() for r in records):raise HTTPException(422,'FUTURE_DATA_REJECTED')
    try:return analyze(request.contract_id,request.as_of.isoformat(),request.maturity.isoformat(),records,request.current_overdue,request.context)
    except ValueError:raise HTTPException(422,'INVALID_OBSERVATIONS') from None
    except Exception:raise HTTPException(503,'ANALYSIS_FAILED') from None
