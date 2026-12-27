// Static UI review only. API requests never reach any running/development financial service.
import http from 'node:http';import fs from 'node:fs';import path from 'node:path';import {fileURLToPath} from 'node:url';
const base=path.dirname(fileURLToPath(import.meta.url));
const servers=[];const mime={'.html':'text/html; charset=utf-8','.js':'text/javascript','.json':'application/json','.css':'text/css','.wasm':'application/wasm','.png':'image/png','.ttf':'font/ttf','.otf':'font/otf'};
for(const [port,relative] of [[14001,'member-app/build/web'],[15174,'staff-web/dist']]){
 const root=path.resolve(base,relative);if(!fs.existsSync(path.join(root,'index.html')))throw Error('BUILD_REQUIRED');
 const server=http.createServer((req,res)=>{
  if(req.headers.host!==`127.0.0.1:${port}`){res.writeHead(403).end();return;}
  if(req.url.startsWith('/api/')){res.writeHead(503,{'Content-Type':'application/json'}).end('{"code":"STATIC_UI_PREVIEW_ONLY","message":"No backend connection"}');return;}
  let name;try{name=decodeURIComponent(req.url.split('?')[0]);}catch{res.writeHead(400).end();return;}
  const target=path.resolve(root,'.'+name);if(target!==root&&!target.startsWith(root+path.sep)){res.writeHead(403).end();return;}
  const file=fs.existsSync(target)&&fs.statSync(target).isFile()?target:path.join(root,'index.html');
  res.writeHead(200,{'Content-Type':mime[path.extname(file)]||'application/octet-stream','Cache-Control':'no-store','X-Content-Type-Options':'nosniff'});fs.createReadStream(file).pipe(res);
 });server.on('error',()=>{for(const own of servers)own.close();process.exitCode=1;setTimeout(()=>process.exit(1),50);});server.listen(port,'127.0.0.1');servers.push(server);
}
for(const signal of ['SIGINT','SIGTERM'])process.on(signal,()=>{for(const server of servers)server.close();process.exit(0);});
