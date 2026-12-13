"""Owned disposable PG/Redis + real JWT/mTLS; FDS approval is the existing explicit fixture."""
from concurrent.futures import ThreadPoolExecutor
from run import http

def exercise_recipients(directory,edge,customer,other,redis,sql,internal,external):
    checks=0
    path='/api/customer/transfers/recipients'
    def check(actual,expected,label):
        nonlocal checks
        if actual!=expected: raise AssertionError(f'{label}: expected {expected!r}, got {actual!r}')
        checks+=1
    def lookup(no='110-2000',auth=customer): return http(edge,'POST',path+'/lookup',{'accountNo':no},auth)
    def recent(auth=customer): return http(edge,'GET',path+'/recent',headers=auth)
    check(recent(),(200,[]),'no completed transfer is an empty list')
    check(lookup(),(200,{'accountNo':'110-2000','name':'f******8'}),'masked minimal recipient')
    check(lookup('110-999999')[0],404,'nonexistent internal account')
    check(lookup('bad')[0],400,'malformed account number')
    check(lookup(auth={'Authorization':'Bearer invalid'})[0],401,'forged JWT blocked')
    # Mask contracts use the actual DB2 name, including Unicode code points.
    for name,masked in [('김','*'),('김수','김*'),('김민수','김*수'),('김가나다','김**다')]:
        sql(internal,f"UPDATE member SET name='{name}' WHERE member_id=8")
        check(lookup()[1].get('name'),masked,'name masking contract')
    sql(internal,"UPDATE member SET name='fixture8' WHERE member_id=8")
    def post(number,target,auth=customer,account=1):
        return http(edge,'POST','/api/customer/transfers',dict(requestNo=number,accountId=account,
            requestType='이체',amount=2,toAccountNo=target,accountPassword='1234'),auth)
    check(post('RQ-RECENT-ONE','110-2000')[0],200,'real paired transfer fixture')
    check(post('RQ-RECENT-TWO','110-2000')[0],200,'second transfer same recipient')
    check(post('RQ-RECENT-THREE','110-3000')[0],200,'different recipient')
    check([r['accountNo'] for r in recent()[1]],['110-3000','110-2000'],'deduplicate by most recent committed entry')
    check(post('RQ-OTHER-MEMBER','110-3000',other,2)[0],200,'other member transfer')
    check([r['accountNo'] for r in recent()[1]],['110-3000','110-2000'],'other member transfer excluded')
    sql(external,"INSERT INTO transfer(request_no,account_id,request_type,amount,to_account_no,status,created_at) VALUES('RQ-ONLY-PENDING',1,'이체',1,'110-1000','처리중',CURRENT_TIMESTAMP)")
    check([r['accountNo'] for r in recent()[1]],['110-3000','110-2000'],'pending DB1 requests cannot enter completed recipients')
    # Committed legacy core ledger records also qualify; cap distinct recipients at ten.
    for index in range(11):
        account=int(sql(internal,f"INSERT INTO account(account_no,member_id,password_hash,created_at) VALUES('110-88{index:03d}',9,crypt('1234',gen_salt('bf',10)),CURRENT_TIMESTAMP) RETURNING account_id"))
        sql(internal,f"INSERT INTO ledger(tx_no,account_id,entry_type,amount,balance_after,counterparty_account_no,created_at) VALUES('TX-RECENT-CAP-{index}',1,'이체출금',1,900,'110-88{index:03d}',CURRENT_TIMESTAMP)")
    check(len(recent()[1]),10,'bounded recent list')
    check(recent()[1][0]['accountNo'],'110-88010','newest entry_id first')
    sql(internal,'REVOKE SELECT ON ledger FROM fink_ledger_app')
    try: check(recent()[0],503,'DB2 read failure is an error, not an empty list')
    finally: sql(internal,'GRANT SELECT ON ledger TO fink_ledger_app')
    # Separate member budget. Exceed the minute window concurrently, not with non-atomic checks.
    for key in redis.client.scan_iter('fink:recipient-lookup:*'): redis.client.delete(key)
    with ThreadPoolExecutor(max_workers=16) as pool:
        codes=list(pool.map(lambda _:lookup()[0],range(16)))
    check(codes.count(200),10,'atomic minute quota')
    check(codes.count(429),6,'excess lookup denied')
    check(lookup(auth=other)[0],200,'member quotas independent')
    daykey=next(redis.client.scan_iter('fink:recipient-lookup:{7}:day:*'))
    redis.client.set(daykey,100,ex=86400)
    for key in redis.client.scan_iter('fink:recipient-lookup:{7}:minute:*'): redis.client.delete(key)
    check(lookup()[0],429,'daily quota')
    for key in redis.client.scan_iter('fink:recipient-lookup:*'): redis.client.delete(key)
    redis.client.execute_command('ACL','SETUSER','default','-eval','-evalsha')
    try:
        check(lookup()[0],503,'quota store failure does not bypass protection')
        check(recent()[0],200,'existing read path remains independent of quota Lua')
    finally: redis.client.execute_command('ACL','SETUSER','default','+eval','+evalsha')
    print(f'FRONT03B recipient real PostgreSQL/Redis/JWT/mTLS assertions passed: {checks}',flush=True)
