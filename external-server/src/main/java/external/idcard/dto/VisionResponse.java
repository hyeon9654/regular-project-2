package external.idcard.dto;


import java.util.List;

// 구글 Vision이 돌려준 응답 (쓰는 칸만, 나머지 칸은 무시됨)
public record VisionResponse(List<Item> responses) {                   // 보낸 사진 순서대로 결과

    public record Item(FullText fullTextAnnotation, Problem error) {}  // 사진 1장의 결과
    public record FullText(String text, List<Page> pages) {}           // 읽은 전체 글자 (줄바꿈 \n 포함) + 위치
    public record Page(List<Block> blocks) {}                          // 쪽 (사진은 1쪽)
    public record Block(List<Paragraph> paragraphs) {}                 // 글 덩어리
    public record Paragraph(List<Word> words) {}                       // 문단
    public record Word(List<Symbol> symbols) {}                        // 단어
    public record Symbol(String text, Box boundingBox) {}              // 글자 하나와 그 위치
    public record Box(List<Point> vertices) {}                         // 글자를 둘러싼 네모의 꼭짓점 4개
    public record Point(Integer x, Integer y) {}                       // 꼭짓점 위치 (0이면 구글이 칸을 빼서 null)
    public record Problem(Integer code, String message) {}             // 이 사진만 실패했을 때 구글이 채움
}

/*
        구글이 보낸 JSON
        "responses": [
{
    "fullTextAnnotation": {
    "text": "주민등록증\n홍길동...",
            "pages": [
    { "blocks": [
        { "paragraphs": [
            { "words": [
                { "symbols": [
                    { "text": "9",
                            "boundingBox": {
                        "vertices": [
                        { "x": 100, "y": 200 }, ...
*/
