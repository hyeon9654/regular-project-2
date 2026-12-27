// Existing Flutter release app + existing login UI. API fixtures are isolated to this browser test.
import test from 'node:test';import assert from 'node:assert/strict';import {spawn} from 'node:child_process';import fs from 'node:fs';import path from 'node:path';import {pathToFileURL} from 'node:url';
const root=path.resolve('../..'),out=path.join(root,'credit-extension/.local/phase095-ui');
const {chromium}=await import(pathToFileURL(path.join(root,'credit-extension/frontend/staff-web/node_modules/playwright-core/index.mjs')));
const cid='11111111-1111-4111-8111-111111111111',op='22222222-2222-4222-8222-222222222222',job='33333333-3333-4333-8333-333333333333';
test('existing Flutter release renders product, transaction recovery and insufficient analysis',{timeout:120000},async()=>{
 let server,browser,page,active=false,state='PREPARED',principal=300000,analysis=false;const checks=[];let lastKey='';const check=(n,v)=>{assert.ok(v,n);checks.push(n);};
 const contract=()=>({contract_id:cid,status:'ACTIVE',external_account_id:7,agreed_limit:1000000,used_principal:principal,available_limit:1000000-principal,annual_rate:.06,payment_day:10,effective_maturity:'2027-12-01'});
 const funding=()=>({intent:{intent_id:op,contract_id:cid,kind:'DRAW',amount:1000,state},command:{payload:{operationId:op}},bankStatus:state==='RECONCILED'?'SUCCEEDED':null,booking:state==='RECONCILED'?[{principal_after:301000,borrowed:1000}]:[]});
 const result=()=>({job_id:job,status:'SUCCEEDED',as_of:'2026-12-27',result:{band:'INSUFFICIENT',score:null,as_of:'2026-12-27',observed_days:1,model_version:'explicit-browser-fixture',summary:{guidance:[]},report:{daily:[]}}});
 try{
  fs.mkdirSync(out,{recursive:true});server=spawn(path.join(root,'credit-extension/database/.venv/Scripts/python.exe'),['-B','-c',"import http.server,functools,sys; http.server.SimpleHTTPRequestHandler.extensions_map.update({'.js':'application/javascript','.mjs':'application/javascript','.wasm':'application/wasm'}); http.server.ThreadingHTTPServer(('127.0.0.1',14002),functools.partial(http.server.SimpleHTTPRequestHandler,directory=sys.argv[1])).serve_forever()",path.join(root,'front/member-app/build/web')],{stdio:'ignore',windowsHide:true});
  for(let i=0;i<50;i++){try{if((await fetch('http://127.0.0.1:14002')).ok)break;}catch{}await new Promise(r=>setTimeout(r,100));}
  browser=await chromium.launch({executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe',headless:true});const context=await browser.newContext({viewport:{width:390,height:844}});
  await context.addInitScript(()=>{localStorage.setItem('flutter.joined','true');localStorage.setItem('flutter.deviceUuid',JSON.stringify('explicit-browser-device-fixture'));});
  await context.route('**/api/**',async route=>{const r=route.request(),p=new URL(r.url()).pathname;let data,status=200;
   if(p==='/api/auth/customer/login'){const token=Buffer.from(JSON.stringify({sub:'7',role:'CUSTOMER',exp:Math.floor(Date.now()/1000)+3600})).toString('base64url');data={accessToken:`explicit.${token}.fixture`};}
   else if(p==='/api/customer/me')data={memberNo:'EXPLICIT-UI-FIXTURE',name:'격리 고객 fixture',phone:'',email:'',address:''};
   else if(p==='/api/customer/accounts')data=[{accountId:7,accountNo:'EXPLICIT-TEST-ACCOUNT',frozen:false}];
   else if(p.endsWith('/balance/copy')){status=404;data={code:'LEDGER_COPY_NOT_FOUND',message:'isolated empty copy'};}
   else if(p.endsWith('/balance'))data={accountId:7,balanceAfter:state==='RECONCILED'?301000:300000,entryId:1,txNo:'EXPLICIT-TEST-LEDGER',occurredAt:'2026-12-27T00:00:00'};
   else if(p.endsWith('/history'))data=[];
   else if(p==='/api/customer/credit/contracts')data=active?[contract()]:[];
   else if(p==='/api/customer/credit/applications')data=[];
   else if(p===`/api/customer/credit/contracts/${cid}`)data=contract();
   else if(p===`/api/customer/credit/contracts/${cid}/invoices`)data=[];
   else if(p===`/api/customer/credit/contracts/${cid}/drawdowns`){check('PERSISTED_KEY_PRESENT',!!r.postDataJSON().requestKey);if(lastKey)check('SAME_KEY_RECOVERY',lastKey===r.postDataJSON().requestKey);lastKey=r.postDataJSON().requestKey;data=funding();}
   else if(p===`/api/customer/credit/contracts/${cid}/funding-authorizations`){check('ORIGINAL_COMMAND_AND_PIN',r.postDataJSON().request.payload.operationId===op&&r.postDataJSON().password==='1234');state='REMOTE_UNKNOWN';data={status:'AUTHORIZED'};}
   else if(p===`/api/customer/credit/funding/${op}`){if(state==='RECONCILED')principal=301000;data=funding();}
   else if(p===`/api/customer/credit/contracts/${cid}/analyses`){if(r.method()==='POST'){analysis=true;data=result();}else data=analysis?[result()]:[];}
   else if(p===`/api/customer/credit/analyses/${job}`)data=result();
   else{status=404;data={code:'FIXTURE_UNAVAILABLE',message:'explicit test route only'};}
   await route.fulfill({status,json:data});
  });
  page=await context.newPage();page.on('pageerror',e=>checks.push('BROWSER_ERROR:'+e.message));page.on('console',m=>{if(m.type()==='error')checks.push('CONSOLE_ERROR:'+m.text());});await page.goto('http://127.0.0.1:14002');await page.waitForSelector('flutter-view',{state:'attached'});await page.locator('flt-semantics-placeholder').evaluateAll(nodes=>nodes.forEach(n=>n.click()));
  for(const n of ['1','2','3','4','5','6'])await page.getByRole('button',{name:n,exact:true}).click();
  await page.getByRole('button',{name:'마이너스통장 보기',exact:true}).click();await page.getByText('Fink! CREDIT LINE',{exact:true}).waitFor();
  await page.screenshot({path:path.join(out,'member-product.png')});check('ORIGINAL_LOGIN_AND_PRODUCT',true);
  await page.getByRole('button',{name:'뒤로',exact:true}).click();active=true;await page.getByRole('button',{name:'마이너스통장 보기',exact:true}).click();await page.getByText('700,000원',{exact:true}).waitFor();await page.screenshot({path:path.join(out,'member-active.png')});check('ACTUAL_CONTRACT_VALUES_RENDER',true);
  await page.getByRole('button',{name:'인출하기',exact:true}).click();for(const n of ['1','0','0','0'])await page.getByRole('button',{name:n,exact:true}).click();await page.getByRole('button',{name:'인출 조건 확인',exact:true}).click();await page.getByRole('button',{name:'동의하고 요청',exact:true}).click();await page.getByRole('button',{name:'계좌 비밀번호 인증',exact:true}).click();await page.getByRole('textbox',{name:'연결 계좌 비밀번호 4자리'}).fill('1234');await page.getByRole('button',{name:'인증',exact:true}).click();await page.getByText('은행 처리 결과 확인 중',{exact:true}).waitFor();await page.screenshot({path:path.join(out,'member-pending.png')});check('UNKNOWN_NOT_SUCCESS',true);
  check('NO_SECRET_IN_PENDING_STORAGE',!(await page.evaluate(()=>Object.values(localStorage).join(' '))).includes('explicit.'));
  state='RECONCILED';await page.getByRole('button',{name:'기존 거래 결과 확인',exact:true}).click();await page.getByText('거래 완료',{exact:true}).waitFor();await page.getByRole('button',{name:'확인',exact:true}).click();await page.getByText('699,000원',{exact:true}).waitFor();check('SUCCESS_RELOADS_CONTRACT',true);
  await page.mouse.move(200,650);await page.mouse.wheel(0,650);await page.getByText('나의 금융 분석',{exact:true}).click();await page.getByRole('button',{name:'오늘 기준 분석 요청',exact:true}).click();await page.getByText('금융 이력이 부족합니다',{exact:true}).waitFor();await page.screenshot({path:path.join(out,'member-insufficient.png')});check('INSUFFICIENT_NOT_ZERO_SCORE',true);
  check('NO_BROWSER_RUNTIME_EXCEPTION',!checks.some(s=>s.startsWith('BROWSER_ERROR:')));
  fs.writeFileSync(path.join(out,'member-result.json'),JSON.stringify({status:'PASS',scope:'REAL_EXISTING_FLUTTER_RELEASE_RENDER;EXPLICIT_HTTP_FIXTURES_NOT_BANK',checks},null,2));
 }catch(e){if(page){await page.screenshot({path:path.join(out,'member-failure.png')});fs.writeFileSync(path.join(out,'member-failure.txt'),String(e)+'\n'+JSON.stringify(checks)+'\n'+await page.locator('body').innerHTML());}throw e;}
 finally{if(browser)await browser.close();if(server)server.kill();}
});
