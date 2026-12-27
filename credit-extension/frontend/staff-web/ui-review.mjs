// Explicit browser API fixtures, not actual customers, FDS or financial transactions.
import {chromium} from 'playwright-core';import {spawn} from 'node:child_process';import fs from 'node:fs';import path from 'node:path';import net from 'node:net';
const root=path.resolve('../..'),out=path.join(root,'.local/ui-review');fs.mkdirSync(out,{recursive:true});
for(const port of [14001,15174])await new Promise((resolve,reject)=>{const probe=net.createServer();probe.once('error',()=>reject(Error('PREVIEW_PORT_IN_USE')));probe.listen(port,'127.0.0.1',()=>probe.close(resolve));});
const own=spawn(process.execPath,['../preview_server.mjs'],{cwd:process.cwd(),stdio:'ignore',windowsHide:true});let browser,customer;const report={status:'IN_PROGRESS',scope:'EXPLICIT_BROWSER_API_FIXTURES_ONLY',checks:[],screenshots:[]};
const id='11111111-1111-4111-8111-111111111111',member='22222222-2222-4222-8222-222222222222',app='33333333-3333-4333-8333-333333333333';
const now=new Date(),future=new Date(Date.now()+180*86400000).toISOString().slice(0,10);let memberStage='NONE',lastKey='',moneyCalls=0,principal=1200000;
const contract=()=>({contract_id:id,member_id:member,agreed_limit:5000000,used_principal:principal,available_limit:5000000-principal,annual_rate:.075,payment_day:10,status:memberStage==='CLOSED'?'CLOSED':'ACTIVE',effective_maturity:future,maturity_date:future});
const application=()=>({application_id:app,member_id:member,status:memberStage,requested_limit:5000000,recommended_limit:5000000,recommended_rate:.075,approved_limit:5000000,approved_rate:.075,payment_day:10,conditions_version:'44444444-4444-4444-8444-444444444444',created_at:now.toISOString()});
function check(name,ok){if(!ok)throw Error(name);report.checks.push(name);}
try{
 for(let i=0;i<40;i++){try{if((await fetch('http://127.0.0.1:15174')).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
 browser=await chromium.launch({executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe',headless:true});const context=await browser.newContext({viewport:{width:1440,height:1000}});
 await context.route('**/api/credit/**',async route=>{
  const req=route.request(),url=new URL(req.url()),p=url.pathname.replace('/api/credit/','');let data={},status=200;
  if(p==='auth')data={username:req.url().includes('15174')?'staff':'customer',authority:req.url().includes('15174')?'CREDIT_APPROVER':'CREDIT_CUSTOMER',csrfToken:'EXPLICIT_UI_CSRF_FIXTURE'};
  else if(p==='contracts')data=['ACTIVE','OVERDUE','MATURED','CLOSED'].includes(memberStage)?[contract()]:[];
  else if(p==='applications')data=memberStage==='NONE'?[]:[application()];
  else if(p===`contracts/${id}/finance`)data={...contract(),current_rate:{annual_rate:.075},debts:{normal_unpaid:memberStage==='OVERDUE'?12000:0,overdue_unpaid:0},delinquency:memberStage==='OVERDUE'?[{resolved_at:null}]:[],...(memberStage==='MATURED'?{effective_maturity:'2020-01-01'}:{})};
  else if(p===`contracts/${id}/drawdowns`){moneyCalls++;check('MONEY_REQUEST_USES_KEY',!!req.headers()['idempotency-key']);if(lastKey)check('RECOVERY_REUSES_SAME_KEY',lastKey===req.headers()['idempotency-key']);lastKey=req.headers()['idempotency-key'];if(moneyCalls===1){status=503;data={code:'UNCONFIRMED',message:'UI fixture response loss'};}else{principal=1201000;data={status:'SUCCEEDED',amount:1000,principal_after:principal,available_after:5000000-principal};}}
  else if(p==='staff/applications')data=[{...application(),status:'SUBMITTED',recommendation_reason:'Explicit UI fixture, not real credit assessment'}];
  else if(p==='staff/contracts')data=[contract()];else if(p==='staff/extensions')data=[];else if(p==='staff/finance/jobs')data=[];
  else if(p===`staff/applications/${app}`)data={...application(),status:'SUBMITTED'};
  else if(p.endsWith('/reviews'))data=[];
  else if(p===`staff/contracts/${id}/finance`)data={...contract(),current_rate:{annual_rate:.075},debts:{normal_unpaid:0,overdue_unpaid:0}};
  else if(p.startsWith('staff/analyses'))data=[{job_id:'55555555-5555-4555-8555-555555555555',contract_id:id,band:'INSUFFICIENT',score:null,status:'SUCCEEDED',as_of:now.toISOString().slice(0,10),model_version:'EXPLICIT_UI_FIXTURE'}];
  else if(p.endsWith('/report'))data={latest_success:{result:{band:'INSUFFICIENT',score:null,guidance:['분석 가능한 이력이 부족합니다.']}}};
  else if(p.endsWith('/invoices')||p.endsWith('/payments')||p.endsWith('/rates')||p.endsWith('/extensions')||p.endsWith('/analyses')||p.endsWith('/transactions')||p.endsWith('/closure'))data=[];
  else{status=404;data={code:'NOT_IN_UI_FIXTURE',message:'Unsupported fixture path'};}
  await route.fulfill({status,contentType:'application/json',body:JSON.stringify(data)});
 });
 const staff=await context.newPage();await staff.goto('http://127.0.0.1:15174');await staff.getByLabel('시연 직원 비밀번호').fill('ui-fixture-only');await staff.getByRole('button',{name:'시연 환경 연결',exact:true}).click();await staff.getByRole('heading',{name:'업무 현황',exact:true}).waitFor();
 await staff.screenshot({path:path.join(out,'staff-dashboard-fixture.png'),fullPage:true});report.screenshots.push('staff-dashboard-fixture.png');check('STAFF_DASHBOARD_RENDERED',true);
 await staff.getByRole('button',{name:'신청 심사',exact:true}).click();await staff.getByRole('button',{name:'상세 보기',exact:true}).first().click();await staff.getByRole('heading',{name:'직원 최종 심사'}).waitFor();await staff.screenshot({path:path.join(out,'staff-review-fixture.png'),fullPage:true});report.screenshots.push('staff-review-fixture.png');check('STAFF_ROW_SELECTION_NO_UUID_INPUT',await staff.getByPlaceholder('신청 ID').count()===0);
 check('STAFF_IDS_NOT_VISIBLE',!(await staff.locator('body').innerText()).includes(app));
 customer=await context.newPage();await customer.setViewportSize({width:430,height:1100});await customer.goto('http://127.0.0.1:14001');await customer.waitForSelector('flutter-view');await customer.waitForTimeout(1500);
 await customer.locator('flt-semantics-placeholder').evaluateAll(nodes=>nodes.forEach(n=>n.click()));
 await customer.getByRole('textbox',{name:'시연 고객 비밀번호'}).fill('ui-fixture-only');await customer.getByRole('button',{name:'시연 환경 연결',exact:true}).click();await customer.getByRole('button',{name:'한도대출 신청하기',exact:true}).waitFor();
 await customer.screenshot({path:path.join(out,'member-before-application-fixture.png'),fullPage:true});report.screenshots.push('member-before-application-fixture.png');check('MEMBER_NO_APPLICATION_RENDERED',true);
 for(const [state,name] of [['SUBMITTED','member-pending-fixture.png'],['APPROVED','member-approved-fixture.png'],['AGREED','member-agreement-fixture.png'],['ACTIVE','member-active-fixture.png'],['OVERDUE','member-overdue-fixture.png'],['MATURED','member-maturity-fixture.png'],['CLOSED','member-closed-fixture.png']]){
  memberStage=state;await customer.mouse.move(0,0);await customer.getByRole('button',{name:'새로고침',exact:true}).click();await customer.waitForTimeout(500);await customer.screenshot({path:path.join(out,name),fullPage:true});report.screenshots.push(name);check('MEMBER_STATE_'+state,true);
 }
 memberStage='ACTIVE';await customer.getByRole('button',{name:'새로고침',exact:true}).click();await customer.waitForTimeout(250);
 const semanticLabels=await customer.locator('flt-semantics[aria-label]').evaluateAll(nodes=>nodes.map(n=>n.getAttribute('aria-label')).join(' '));check('MEMBER_IDS_NOT_VISIBLE',!semanticLabels.includes(id));
 await customer.getByRole('textbox',{name:'거래 금액 (원)'}).click();await customer.keyboard.press('Control+A');await customer.keyboard.insertText('1000');await customer.keyboard.press('Tab');await customer.waitForTimeout(200);await customer.getByRole('button',{name:'인출하기',exact:true}).click();await customer.getByRole('button',{name:'확인',exact:true}).click();await customer.getByRole('button',{name:'이전 요청 결과 확인',exact:true}).waitFor();
 check('NO_AUTH_IN_PENDING_STORAGE',await customer.evaluate(()=>!Object.values(localStorage).join(' ').includes('Basic ')&&!Object.values(localStorage).join(' ').includes('ui-fixture-only')));
 await customer.reload();await customer.waitForSelector('flutter-view');await customer.locator('flt-semantics-placeholder').evaluateAll(nodes=>nodes.forEach(n=>n.click()));await customer.getByRole('textbox',{name:'시연 고객 비밀번호'}).fill('ui-fixture-only');await customer.getByRole('button',{name:'시연 환경 연결',exact:true}).click();await customer.getByRole('button',{name:'이전 요청 결과 확인',exact:true}).click();await customer.getByRole('button',{name:'이전 요청 결과 확인',exact:true}).waitFor({state:'hidden'});check('PENDING_SURVIVES_RELOAD_WITHOUT_AUTH_STORAGE',moneyCalls===2);
 await customer.getByRole('button',{name:'금융 분석',exact:true}).click();await customer.waitForTimeout(300);
 const analysisLabels=await customer.locator('flt-semantics').evaluateAll(nodes=>nodes.map(n=>[n.getAttribute('aria-label'),n.getAttribute('aria-valuetext'),n.textContent].join(' ')).join(' '));check('ANALYSIS_INSUFFICIENT_NOT_ZERO',analysisLabels.includes('분석 이력 부족')&&analysisLabels.includes('미확정 / 정보 없음')&&!analysisLabels.includes('0%'));
 await customer.screenshot({path:path.join(out,'member-analysis-fixture.png'),fullPage:true});report.screenshots.push('member-analysis-fixture.png');
 report.status='PASS';console.log('UI_REVIEW_PASS '+report.checks.length+' checks; fixture rendering only');
}catch(error){report.status='FAIL';report.error=String(error.message).slice(0,300);if(customer){await customer.screenshot({path:path.join(out,'member-failure-fixture.png'),fullPage:true});report.customerSemantics=await customer.locator('flt-semantics[aria-label]').evaluateAll(nodes=>nodes.map(n=>n.getAttribute('aria-label')).join(' ').slice(0,1500));}throw Error('UI_REVIEW_FAILED; inspect ignored report');}
finally{if(browser)await browser.close();own.kill('SIGTERM');fs.writeFileSync(path.join(out,'result.json'),JSON.stringify(report,null,2));}
