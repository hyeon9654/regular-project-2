package com.bank.external.idcard.dto;

import java.util.Base64;
import java.util.List;

// 구글 Vision에 보내는 요청 (JSON 모양 그대로)
public record VisionRequest(List<Item> requests) {                    // 사진 여러 장을 한 번에 보낼 수 있는 모양 (우리는 1장)

    public record Item(Image image, List<Feature> features, Context imageContext) {}  // 사진 1장에 대한 요청
    public record Image(String content) {}                            // 사진 내용 (base64 글자)
    public record Feature(String type) {}                             // 무엇을 할지 (글자 읽기)
    public record Context(List<String> languageHints) {}              // 힌트 (한국어)

    // 사진 바이트 → 구글 요청 모양
    public static VisionRequest of(byte[] imageBytes) {
        String content = Base64.getEncoder().encodeToString(imageBytes);   // Base64: 바이트를 JSON에 넣을 수 있는 글자로 바꿈
        Item item = new Item(
                new Image(content),
                List.of(new Feature("DOCUMENT_TEXT_DETECTION")),       // 글자가 빽빽한 문서용 읽기
                new Context(List.of("ko")));                           // 한국어라고 알려 줌
        return new VisionRequest(List.of(item));
    }
}