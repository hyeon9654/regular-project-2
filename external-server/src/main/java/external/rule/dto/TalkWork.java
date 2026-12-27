package external.rule.dto;

// 대화방으로 할 일 (서버3 rule_worker.py의 do_job에 적힌 글자와 같아야 함)
public enum TalkWork {
    READ,     // 대화 불러오기
    DELETE    // 대화 지우기
}