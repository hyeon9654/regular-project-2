let authorization='',csrf='',generation=0;
export const sessionGeneration=()=>generation;
export function disconnect(){generation++;authorization='';csrf='';}
export class ApiError extends Error{constructor(status,code){super('요청을 처리하지 못했습니다.');this.status=status;this.code=code;}}
export function message(error){if(error.status===401)return '인증이 만료되었거나 연결 정보를 확인할 수 없습니다.';if(error.status===403)return '현재 직원에게 허용되지 않은 업무입니다.';if(error.status===409)return '이미 처리되었거나 진행 중인 요청입니다. 내역을 새로 조회하세요.';if(error.status===400||error.status===422)return '한도·금리·기일 및 현재 처리 상태를 확인하세요.';return '연결 또는 처리 결과를 확인하지 못했습니다. 처리 이력을 확인한 뒤 다시 시도하세요.';}
export async function api(path,body,key){
 const e=generation,token=authorization;if(!token)throw new ApiError(401,'UNAUTHORIZED');
 if(body!==undefined){const me=await api('auth');if(e!==generation)throw new ApiError(401,'SESSION_CHANGED');csrf=me.csrfToken;}
 const response=await fetch('/api/credit/'+path,{method:body===undefined?'GET':'POST',credentials:'same-origin',headers:{Authorization:token,'Content-Type':'application/json',...(csrf?{'X-XSRF-TOKEN':csrf}:{}),...(key?{'Idempotency-Key':key}:{})},body:body===undefined?undefined:JSON.stringify(body),signal:AbortSignal.timeout(20000)});
 if(e!==generation)throw new ApiError(401,'SESSION_CHANGED');let value;try{value=await response.json();}catch{throw new ApiError(503,'UNCONFIRMED');}if(!response.ok)throw new ApiError(response.status,value.code);return value;
}
export async function connect(password){const e=generation;authorization='Basic '+btoa('staff:'+password);try{const me=await api('auth');if(me.authority!=='CREDIT_APPROVER')throw new ApiError(403,'FORBIDDEN');return me;}catch(error){if(e===generation){authorization='';csrf='';}throw error;}}
