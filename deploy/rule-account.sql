-- 업무 규정 도우미: AI 서버가 rule_chunk 표만 쓰는 DB 계정 (DB1에서 관리자 계정으로 실행)
-- 순서: 1) 이 파일 → 2) psql의 \password fink_ai_app 으로 비밀번호 → 3) rule_chunk.sql → 4) AI 서버에서 python -m rule.save
-- 비밀번호는 여기에 적지 않는다. 여러 번 실행해도 된다.

CREATE EXTENSION IF NOT EXISTS vector;                       -- 벡터 검색 기능 켜기 (RDS는 설치 없이 이 줄만)

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'fink_ai_app') THEN   -- 계정이 아직 없으면
CREATE ROLE fink_ai_app LOGIN;                                           -- 로그인만 되는 빈 계정 만들기
END IF;
EXECUTE format('GRANT CONNECT ON DATABASE %I TO fink_ai_app', current_database());   -- 지금 이 DB에 접속할 수 있게 (DB 이름을 박지 않음)
END
$$;

ALTER ROLE fink_ai_app SET statement_timeout = '10s';        -- 10초 넘는 SQL은 멈춤 (검색은 1초 안쪽)
ALTER ROLE fink_ai_app CONNECTION LIMIT 5;                   -- 동시에 5개까지만 연결 (일꾼 하나 + 저장 한 번이면 충분)

-- 대화 기록 표를 둘 칸 (PostgresSaver의 setup()이 이 안에 표 4개를 만듦)
CREATE SCHEMA IF NOT EXISTS chat;                            -- chat = 대화, 표를 모아 두는 칸 만들기
GRANT USAGE, CREATE ON SCHEMA chat TO fink_ai_app;           -- 이 칸에 들어가고 표를 만들 수 있게
ALTER ROLE fink_ai_app SET search_path = chat, public;       -- 표 이름만 쓰면 chat 먼저, 없으면 public에서 찾기