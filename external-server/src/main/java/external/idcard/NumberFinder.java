package external.idcard;

import external.idcard.dto.VisionResponse;
import org.springframework.security.core.parameters.P;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class NumberFinder {

    // 구글 답에서 단어만 전부 꺼내기
    // 예: [홍길동, 950101, -, 1234567]
    private List<VisionResponse.Word> findWords(VisionResponse.FullText fullText){
        return fullText.pages().stream()                                      // flastMap : 상자를 열어서 안에 든 것들을 한 줄로 늘어놓는 메서드
                .flatMap(page -> page.blocks().stream())                // 쪽 안의 덩어리들 꺼내기
                .flatMap(block -> block.paragraphs().stream())          // 덩어리 안의 문단들 꺼내기
                .flatMap(paragraph -> paragraph.words().stream())   // 문단 안의 단어들 꺼내기
                .toList();
    }
}
