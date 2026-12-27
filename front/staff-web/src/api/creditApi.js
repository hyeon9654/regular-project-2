import client, { SERVER_LOGIN, getCsrf } from './client';

// Credit always uses the existing authenticated server1 boundary; no staffData/sample fallback.
export async function creditRead(path) {
  if (!SERVER_LOGIN) throw new Error('실제 직원 로그인 설정이 필요합니다. VITE_SERVER_LOGIN=true로 기존 직원 로그인을 사용해 주세요.');
  return (await client.get(`/api/staff/credit${path}`)).data;
}
export async function creditWrite(path, body) {
  if (!SERVER_LOGIN) throw new Error('실제 직원 로그인 후 이용해 주세요.');
  await getCsrf();
  return (await client.post(`/api/staff/credit${path}`, body)).data;
}
export const creditState = (state) => ({SUBMITTED:'심사 대기',APPROVED:'승인',REJECTED:'반려',AGREED:'고객 약정 중',ACTIVATED:'활성화',AGREEMENT_PENDING:'약정 대기',ACTIVE:'이용 중',CLOSED:'종료',REQUESTED:'신청',APPLIED:'연장 완료',PREPARED:'계좌 인증 대기',REMOTE_UNKNOWN:'은행 결과 미확정',REMOTE_CONFIRMED:'은행 확인 · 금융 반영 중',CREDIT_COMMITTED:'금융 반영 · 대사 중',RECONCILED:'대사 완료',REVIEW_REQUIRED:'직원 확인 필요'}[state] || '상태 확인 필요');
export const creditMoney = (value) => value == null ? '미확정' : `${Number(value).toLocaleString('ko-KR')}원`;
