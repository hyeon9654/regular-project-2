package com.bank.external.idcard.dto;

import java.util.List;

// 구글 Vision이 돌려준 응답 (쓰는 칸만, 나머지 칸은 무시됨)
public record VisionResponse(List<Item> responses) {                   // 보낸 사진 순서대로 결과

    public record Item(FullText fullTextAnnotation, Problem error) {}  // 사진 1장의 결과
    public record FullText(String text) {}                             // 읽은 전체 글자 (줄바꿈 \n 포함)
    public record Problem(Integer code, String message) {}             // 이 사진만 실패했을 때 구글이 채움
}