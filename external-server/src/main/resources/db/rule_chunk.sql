-- 업무 규정 도우미: 법령 조각 표 (pgvector를 먼저 설치한 PC에서만 실행)
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE IF NOT EXISTS public.rule_chunk (
                                                 chunk_id    BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,  -- 조각 번호 (DB가 1씩 늘려 줌)
                                                 law_name    VARCHAR(100) NOT NULL,                                  -- 법 이름
    article_no  VARCHAR(20)  NOT NULL,                                  -- 조항 번호 (제4조)
    title       VARCHAR(200) NOT NULL,                                  -- 조항 제목 (지급정지)
    part_no     INTEGER      NOT NULL,                                  -- 조항 안에서 몇 번째 조각
    content     TEXT         NOT NULL,                                  -- 조각 글 (검색용)
    full_text   TEXT         NOT NULL,                                  -- 조항 전체 글 (답 쓸 때)
    law_date    DATE         NOT NULL,                                  -- 시행일
    embedding   vector(384)  NOT NULL,                                  -- 글을 바꾼 숫자 384개
    created_at  TIMESTAMP    NOT NULL DEFAULT now(),                    -- 저장한 시각
    UNIQUE (law_name, article_no, part_no)                              -- 같은 조각이 두 번 못 들어가게
    );

-- 먼저 할 것: CREATE ROLE fink_ai_app LOGIN PASSWORD (비밀번호는 여기에 적지 않기)
GRANT USAGE ON SCHEMA public TO fink_ai_app;                           -- public 안의 표를 찾을 수 있게
GRANT SELECT, INSERT, DELETE ON public.rule_chunk TO fink_ai_app;      -- 조회, 추가, 삭제만
