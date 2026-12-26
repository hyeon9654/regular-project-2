// Dedicated same-origin server. No credentials injected, no cross-origin allowance.
import http from 'node:http';import fs from 'node:fs';import path from 'node:path';import {fileURLToPath} from 'node:url';
const root=path.join(path.dirname(fileURLToPath(import.meta.url)),'build/web');
if(!fs.existsSync(path.join(root,'index.html')))throw Error('Build first: flutter build web');
http.createServer((req,res)=>{
 if(req.headers.host!=='127.0.0.1:14000'){res.writeHead(403).end();return;}
 if(req.url.startsWith('/api/credit/')){
  if(req.headers.origin&&req.headers.origin!=='http://127.0.0.1:14000'){res.writeHead(403).end();return;}
  const upstream=http.request({hostname:'127.0.0.1',port:18080,path:req.url,method:req.method,headers:{...req.headers,host:'127.0.0.1:18080'},timeout:20000},r=>{res.writeHead(r.statusCode,r.headers);r.pipe(res);});
  upstream.on('timeout',()=>upstream.destroy());upstream.on('error',()=>{if(!res.headersSent)res.writeHead(502,{'Content-Type':'application/json'});res.end('{"code":"UPSTREAM_UNAVAILABLE","message":"Result unknown; check prior request before retry"}');});req.pipe(upstream);return;
 }
 let name;try{name=decodeURIComponent(req.url.split('?')[0]);}catch{res.writeHead(400).end();return;}
 const target=path.resolve(root,'.'+name);if(!target.startsWith(root+path.sep)&&target!==root){res.writeHead(403).end();return;}
 const file=fs.existsSync(target)&&fs.statSync(target).isFile()?target:path.join(root,'index.html');
 const mime={'.html':'text/html','.js':'text/javascript','.json':'application/json','.css':'text/css','.wasm':'application/wasm','.png':'image/png','.ttf':'font/ttf'};
 res.writeHead(200,{'Content-Type':mime[path.extname(file)]||'application/octet-stream','Cache-Control':'no-store','X-Content-Type-Options':'nosniff'});fs.createReadStream(file).pipe(res);
}).listen(14000,'127.0.0.1',()=>console.log('Credit member: http://127.0.0.1:14000'));
