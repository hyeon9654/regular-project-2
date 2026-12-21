-- Grafana가 감사로그만 읽는 DB 계정 (DB1에서 한 번만 실행)
-- 비밀번호는 여기에 적지 않는다. 실행한 뒤 psql의 \password grafana_audit 로 따로 정한다.
CREATE ROLE grafana_audit LOGIN;                                   -- Grafana 전용 계정
GRANT CONNECT ON DATABASE bank_external TO grafana_audit;
ALTER ROLE grafana_audit SET default_transaction_read_only = on;   -- 읽기만 하도록 기본값 설정
ALTER ROLE grafana_audit SET statement_timeout = '10s';            -- 10초 넘는 조회는 멈춤
GRANT USAGE ON SCHEMA public TO grafana_audit;                     -- public 안에 들어갈 수 있게
GRANT SELECT ON public.audit TO grafana_audit;                     -- audit 표 읽기만 허락
