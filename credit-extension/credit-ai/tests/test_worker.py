"""Transport unit tests only; these are not evidence of a running Redis instance."""
from uuid import uuid4
from credit_ai import worker

class Transport:
    def __init__(self,events):self.events=events
    def xack(self,*args):self.events.append('ACK')

def test_ack_after_persisted_completion(monkeypatch):
    events=[]
    def request(path,body=None,worker=False,csrf=None):
        if path=='/auth':return {'csrfToken':'test-token'}
        if path.endswith('/claim'):return {'claimed':True,'lease_token':str(uuid4()),'snapshot':{}}
        if path=='/v1/analyze':events.append('INFER');return {'band':'LOW'}
        events.append('STORED');return {'status':'STORED'}
    monkeypatch.setattr(worker,'http_json',request)
    worker.handle(Transport(events),'1-0',{'job_id':str(uuid4())})
    assert events==['INFER','STORED','ACK']

def test_failure_recorded_but_not_acknowledged_for_recovery(monkeypatch):
    events=[]
    def request(path,body=None,worker=False,csrf=None):
        if path=='/auth':return {'csrfToken':'test-token'}
        if path.endswith('/claim'):return {'claimed':True,'lease_token':str(uuid4()),'snapshot':{}}
        if path=='/v1/analyze':raise RuntimeError('simulated unavailable')
        assert body['errorCode']=='ANALYSIS_WORKER_FAILED';events.append('FAILED_RECORDED');return {}
    monkeypatch.setattr(worker,'http_json',request)
    worker.handle(Transport(events),'1-0',{'job_id':str(uuid4())})
    assert events==['FAILED_RECORDED']
