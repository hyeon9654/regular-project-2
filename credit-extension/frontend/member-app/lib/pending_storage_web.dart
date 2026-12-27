import 'package:web/web.dart' as web;
String _key(String owner)=>'fink.credit.pending.v1.$owner';
String? readPending(String owner){try{return web.window.localStorage.getItem(_key(owner));}catch(_){return null;}}
bool savePending(String owner,String value){try{web.window.localStorage.setItem(_key(owner),value);return true;}catch(_){return false;}}
void clearPending(String owner){try{web.window.localStorage.removeItem(_key(owner));}catch(_){/* never resend automatically */}}
