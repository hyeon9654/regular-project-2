"""Independent Redis stream transport; PostgreSQL-backed Spring jobs are authoritative.

ACK only after stored success or recorded terminal failure. Redis is optional and
this module never connects at import time. No team stream, DB credentials or FDS.
"""
import os,json,time,base64,urllib.request,urllib.error
from uuid import UUID,uuid4
import redis

STREAM='credit:analysis:v1:jobs';GROUP='credit-analysis-v1';FAILED='credit:analysis:v1:failed'

def http_json(path,body=None,worker=False,csrf=None):
    if worker:
        password=os.environ.get('CREDIT_ANALYSIS_WORKER_PASSWORD','')
        if len(password)<32:raise RuntimeError('WORKER_AUTH_NOT_CONFIGURED')
        auth='Basic '+base64.b64encode(('analysis-worker:'+password).encode()).decode();base='http://127.0.0.1:18080/api/credit'
    else:
        token=os.environ.get('CREDIT_AI_SERVICE_TOKEN','')
        if len(token)<32:raise RuntimeError('AI_AUTH_NOT_CONFIGURED')
        auth='Bearer '+token;base='http://127.0.0.1:18000'
    headers={'Authorization':auth,'Content-Type':'application/json'}
    if csrf:headers.update({'Cookie':'XSRF-TOKEN='+csrf,'X-XSRF-TOKEN':csrf})
    request=urllib.request.Request(base+path,data=None if body is None else json.dumps(body).encode(),headers=headers)
    with urllib.request.urlopen(request,timeout=10) as response:return json.load(response)

def handle(client,message_id,fields):
    job=str(UUID(fields['job_id']))
    csrf=http_json('/auth',worker=True)['csrfToken']
    state=http_json('/analysis-worker/jobs/'+job+'/claim',{},True,csrf)
    if not state['claimed']:
        if state['status']=='SUCCEEDED' or(state['status']=='FAILED' and state['attempts']>=3):client.xack(STREAM,GROUP,message_id)
        return
    try:
        result=http_json('/v1/analyze',state['snapshot'])
        http_json('/analysis-worker/jobs/'+job+'/complete',{'leaseToken':state['lease_token'],'result':result},True,csrf)
        client.xack(STREAM,GROUP,message_id)
    except Exception:
        # Never persist raw exception text, headers, credentials or financial payloads.
        http_json('/analysis-worker/jobs/'+job+'/complete',{'leaseToken':state['lease_token'],'errorCode':'ANALYSIS_WORKER_FAILED'},True,csrf)
        # Leave pending. XAUTOCLAIM re-delivers after the Spring lease expires.

def main():
    if os.getenv('CREDIT_ANALYSIS_REDIS_ENABLED')!='true':raise RuntimeError('DEDICATED_REDIS_NOT_ENABLED')
    client=redis.Redis(host='127.0.0.1',port=16380,db=0,decode_responses=True,socket_connect_timeout=2,socket_timeout=6)
    client.ping()
    try:client.xgroup_create(STREAM,GROUP,id='0',mkstream=True)
    except redis.ResponseError as e:
        if 'BUSYGROUP' not in str(e):raise
    consumer='credit-'+str(uuid4())
    while True:
        recovered=client.xautoclaim(STREAM,GROUP,consumer,65000,'0-0',count=10)
        messages=recovered[1] if recovered else []
        if not messages:
            batches=client.xreadgroup(GROUP,consumer,{STREAM:'>'},count=10,block=2000)
            messages=[item for _,batch in batches for item in batch]
        for message_id,fields in messages:
            try:handle(client,message_id,fields)
            except (KeyError,ValueError):
                client.xadd(FAILED,{'message_id':message_id,'error':'INVALID_JOB_REFERENCE'},maxlen=1000)
                client.xack(STREAM,GROUP,message_id)
            except Exception:time.sleep(1) # Pending remains; authoritative job attempts capped at three.

if __name__=='__main__':
    try:main()
    except KeyboardInterrupt:pass
    except Exception:raise SystemExit('CREDIT_ANALYSIS_WORKER_UNAVAILABLE (dedicated environment/auth required)') from None
