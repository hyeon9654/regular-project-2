// Existing Chrome only; credentials are read through DPAPI helper stdout into memory, never logged.
import {chromium} from 'playwright-core';import {spawnSync} from 'node:child_process';import path from 'node:path';import fs from 'node:fs';
const root=path.resolve('../..'),db=path.join(root,'database');
const raw=spawnSync(path.join(db,'.venv/Scripts/python.exe'),['-B','-c','import json;from demo import load;print(json.dumps(load()))'],{cwd:db,encoding:'utf8',windowsHide:true});
if(raw.status!==0)throw Error('DEMO_CREDENTIALS_UNAVAILABLE');const accounts=JSON.parse(raw.stdout);
const browser=await chromium.launch({executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe',headless:true});
let checks=0,lastRequest={};function check(v){if(!v)throw Error('BROWSER_CHECK_FAILED');checks++;}
try{
 const context=await browser.newContext();const staff=await context.newPage();staff.on('dialog',d=>d.accept());await staff.goto('http://127.0.0.1:15173');await staff.screenshot({path:path.join(root,'.local/phase08-staff-login.png')});
 await staff.getByLabel('직원 비밀번호').fill(accounts.staff.password);await staff.getByRole('button',{name:'로그인',exact:true}).click();await staff.getByRole('button',{name:'신청 목록',exact:true}).waitFor();check(true);
 const member=await context.newPage();await member.goto('http://127.0.0.1:14000');await member.waitForTimeout(3000);await member.screenshot({path:path.join(root,'.local/phase08-member-login.png')});check(await member.locator('flutter-view').count()>0);
 // Browser same-origin API check supplements UI rendering; it is not a complete click-through Flutter test.
 async function request(page,name,url,body){const outcome=await page.evaluate(async({name,password,url,body})=>{const auth='Basic '+btoa(name+':'+password);const identity=await fetch('/api/credit/auth',{headers:{Authorization:auth}});const me=await identity.json();const r=await fetch('/api/credit/'+url,{method:body===undefined?'GET':'POST',headers:{Authorization:auth,'Content-Type':'application/json','X-XSRF-TOKEN':me.csrfToken,'Idempotency-Key':'browser-'+url.replaceAll('/','-')},body:body===undefined?undefined:JSON.stringify(body)});return {status:r.status,data:await r.json()};},{name,password:accounts[name].password,url,body});lastRequest={path:url,status:outcome.status,code:outcome.data.code};return outcome;}
 check((await request(member,'customer','staff/applications')).status===403);
 check((await request(staff,'staff','contracts')).status===403);
 const contracts=await request(member,'customer','contracts');check(contracts.status===200);
 const apps=await request(member,'customer','applications');check(apps.status===200);
 // New isolated demo session is required for this workflow; existing rows are preserved.
 const submitted=await request(member,'customer','applications',{requestedLimit:500000,paymentDay:10});check(submitted.status===200);const app=submitted.data.application_id;
 await staff.getByLabel('대상 식별자').fill(app);await staff.getByLabel('사유',{exact:true}).fill('독립 브라우저 검증');await staff.getByRole('button',{name:'승인',exact:true}).click();await staff.getByText('직원 최종 심사').waitFor();
 await staff.waitForTimeout(500);
 const condition=await request(member,'customer',`applications/${app}/conditions`);check(condition.status===200);const cv=condition.data.conditions_version;
 const terms=await request(member,'customer','terms');check(terms.status===200);
 check((await request(member,'customer',`applications/${app}/consent`,{conditionsVersion:cv,termsVersion:terms.data[0].terms_version,agree:true})).status===200);
 const issued=await request(member,'customer',`applications/${app}/otp`,{});check(issued.status===200);const challenge=issued.data.challenge_id;
 const code=spawnSync(path.join(db,'.venv/Scripts/python.exe'),['-B','-c','import sys;from demo import otp_value;print(otp_value(sys.argv[1]))',challenge],{cwd:db,encoding:'utf8',windowsHide:true});if(code.status!==0)throw Error('OTP_FIXTURE_UNAVAILABLE');
 check((await request(member,'customer',`applications/${app}/otp/verify`,{challengeId:challenge,code:code.stdout.trim()})).status===200);
 const activated=await request(member,'customer',`applications/${app}/activate`,{challengeId:challenge,conditionsVersion:cv});check(activated.status===200);const cid=activated.data.contract_id;
 const drawn=await request(member,'customer',`contracts/${cid}/drawdowns`,{amount:1000});check(drawn.status===200);
 check((await request(member,'customer',`contracts/${cid}/payment-preview`,{amount:1000,mode:'GENERAL'})).status===200);
 check((await request(member,'customer',`contracts/${cid}/payments`,{amount:1000,mode:'GENERAL'})).status===200);
 const finance=await request(member,'customer',`contracts/${cid}/finance`);check(finance.status===200&&Number(finance.data.used_principal)===0&&Number(finance.data.available_limit)===500000);
 check((await request(member,'customer',`contracts/${cid}/invoices`)).status===200);
 const analyzed=await request(member,'customer',`contracts/${cid}/analyses`,{asOf:new Date(Date.now()+9*3600000).toISOString().slice(0,10)});check(analyzed.status===200&&analyzed.data.status==='SUCCEEDED'&&analyzed.data.result.band==='INSUFFICIENT');
 const report=await request(member,'customer',`contracts/${cid}/report`);check(report.status===200&&report.data.latest_success!==null);
 console.log('BROWSER_PASS '+checks+' checks; staff UI login + Flutter rendering + proxy roles/read APIs; full transaction click-through NOT_TESTED');
 fs.writeFileSync(path.join(root,'.local/phase08-browser.json'),JSON.stringify({status:'PASS',checks,scope:'STAFF_UI_LOGIN_APPROVAL_FLUTTER_RENDER_BROWSER_PROXY_FINANCE_ANALYSIS',fullFinancialClickThrough:'NOT_TESTED'}));
}catch(e){fs.writeFileSync(path.join(root,'.local/phase08-browser.json'),JSON.stringify({status:'FAIL',checks,lastRequest,error:'BROWSER_CHECK_FAILED'}));throw Error('BROWSER_FAILED_CHECK_'+checks);}finally{await browser.close();}
