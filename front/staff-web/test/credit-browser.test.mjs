// Browser fixtures live only in this test. No bank, SMS, shared Redis or real login is used.
import test from 'node:test';
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import {pathToFileURL} from 'node:url';
const root=path.resolve('../..'),out=path.join(root,'credit-extension/.local/phase095-ui');
const {chromium}=await import(pathToFileURL(path.join(root,'credit-extension/frontend/staff-web/node_modules/playwright-core/index.mjs')));
const aid='11111111-1111-4111-8111-111111111111',cid='22222222-2222-4222-8222-222222222222',iid='33333333-3333-4333-8333-333333333333',eid='44444444-4444-4444-8444-444444444444';
test('existing employee app uses real credit routes, CSRF and server approval capability', {timeout:60000}, async()=>{
 fs.mkdirSync(out,{recursive:true});let server,browser;const checks=[];const check=(name,ok)=>{assert.ok(ok,name);checks.push(name);};
 let leader=true,approved=false,recovered=false,extended=false;
 const app=()=>({application_id:aid,platform_subject:42,status:approved?'APPROVED':'SUBMITTED',requested_limit:1000000,recommended_limit:1000000,recommended_rate:.06,payment_day:10,recommendation_reason:'Explicit isolated browser fixture'});
 const contract={contract_id:cid,status:'ACTIVE',agreed_limit:1000000,used_principal:300000,available_limit:700000,effective_maturity:'2027-12-01'};
 try{
  server=spawn(process.execPath,['node_modules/vite/bin/vite.js','preview','--host','127.0.0.1','--port','15175','--strictPort'],{cwd:process.cwd(),stdio:'ignore',windowsHide:true});
  for(let i=0;i<50;i++){try{if((await fetch('http://127.0.0.1:15175')).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
  browser=await chromium.launch({executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe',headless:true});
  async function pageFor(role){
   const context=await browser.newContext({viewport:{width:1440,height:1000}});
   await context.addInitScript(user=>sessionStorage.setItem('user',JSON.stringify(user)),{name:'격리 직원 fixture',role});
   await context.route('**/csrf',r=>r.fulfill({status:200,headers:{'set-cookie':'XSRF-TOKEN=explicit-csrf-fixture; Path=/'},json:{}}));
   await context.route('**/api/**',async route=>{
    const r=route.request(),p=new URL(r.url()).pathname.replace('/api/staff/credit','');let data,status=200;
    if(r.method()==='POST')check('CSRF_'+p,r.headers()['x-xsrf-token']==='explicit-csrf-fixture');
    if(p==='/identity')data={authorities:leader?['CREDIT_STAFF','CREDIT_APPROVER']:['CREDIT_STAFF']};
    else if(p==='/applications')data=[app()];
    else if(p==='/contracts')data=[contract];
    else if(p===`/applications/${aid}`)data=app();
    else if(p===`/applications/${aid}/reviews`)data=[];
    else if(p===`/applications/${aid}/decision`){check('APPROVAL_BODY',r.postDataJSON().approvedLimit===900000&&r.postDataJSON().approvedRate===.065);approved=true;data=app();}
    else if(p===`/contracts/${cid}`)data=contract;
    else if(p===`/contracts/${cid}/invoices`)data=[{invoice_id:'invoice-fixture',normal_unpaid:1000,overdue_unpaid:0,due_date:'2026-12-28'}];
    else if(p===`/contracts/${cid}/payments`||p===`/contracts/${cid}/rates`)data=[];
    else if(p===`/contracts/${cid}/transactions`)data=[{intent_id:iid,kind:'GENERAL_REPAY',amount:1000,state:recovered?'RECONCILED':'REVIEW_REQUIRED',principal_paid:0,normal_paid:1000,overdue_paid:0}];
    else if(p===`/contracts/${cid}/extensions`)data=[{extension_id:eid,status:extended?'APPROVED':'REQUESTED',new_maturity:'2028-12-01'}];
    else if(p===`/extensions/${eid}/decision`){check('EXTENSION_BODY',r.postDataJSON().annualRate===.07);extended=true;data={status:'APPROVED'};}
    else if(p===`/funding/${iid}/recover`){check('RECOVERY_REASON',!!r.postDataJSON().reason);recovered=true;data={state:'RECONCILED'};}
    else {status=403;data={code:'FORBIDDEN',message:'Explicit fixture does not expose this path'};}
    await route.fulfill({status,json:data});
   });
   const page=await context.newPage();page.on('dialog',dialog=>dialog.accept());return page;
  }
  const page=await pageFor('팀장');await page.goto('http://127.0.0.1:15175/credit');await page.getByRole('heading',{name:'마이너스통장 관리'}).waitFor();
  await page.getByRole('button',{name:'조회',exact:true}).click();await page.getByRole('heading',{name:'신청 상세'}).waitFor();
  await page.getByLabel('승인 한도 (원)').fill('900000');await page.getByLabel('승인 연이율 (%)').fill('6.5');await page.getByLabel('심사·확인 사유').fill('격리 UI 승인 근거');await page.getByRole('button',{name:'조건 승인',exact:true}).click();await page.getByText('심사 결과를 저장했습니다.').waitFor();check('ACTUAL_APPROVAL_ROUTE',approved);
  await page.getByRole('button',{name:/계약 관리/}).click();await page.getByRole('button',{name:'조회',exact:true}).click();await page.getByRole('heading',{name:'계약 상세'}).waitFor();
  await page.getByLabel('심사·확인 사유').fill('은행 확정 결과 확인 fixture');await page.getByRole('button',{name:'은행 결과 확인 복구'}).click();await page.getByText('확정된 은행 결과에 대한 복구·대사를 완료했습니다.').waitFor();check('CONFIRMED_RECOVERY_ROUTE',recovered);
  await page.getByLabel('승인 연이율 (%)').fill('7');await page.getByLabel('심사·확인 사유').fill('격리 연장 검토');await page.getByRole('button',{name:'연장 조건 승인'}).click();await page.getByText('연장 심사 결과를 저장했습니다.').waitFor();check('EXTENSION_ROUTE',extended);
  await page.evaluate(()=>window.scrollTo(0,0));await page.screenshot({path:path.join(out,'staff-credit.png'),fullPage:true});
  leader=false;const member=await pageFor('사원');await member.goto('http://127.0.0.1:15175/credit');await member.getByRole('button',{name:'조회',exact:true}).click();await member.getByText('현재 서버가 확인한 최종 승인·복구 권한이 없습니다. 조회만 이용할 수 있습니다.').waitFor();check('SERVER_CAPABILITY_GATES_APPROVAL',await member.getByRole('button',{name:'조건 승인',exact:true}).count()===0);
  fs.writeFileSync(path.join(out,'staff-result.json'),JSON.stringify({status:'PASS',scope:'REAL_EXISTING_REACT_RENDER;EXPLICIT_HTTP_FIXTURES_NOT_BANK',checks},null,2));
 }finally{if(browser)await browser.close();if(server)server.kill();}
});
