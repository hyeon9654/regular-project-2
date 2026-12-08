package external.idcard.tool;

import external.idcard.dto.VisionResponse;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class BackNumberFinder {

    // 주민번호 모양: 숫자 6개 - 숫자 7개 (뒤 7개만 괄호로 묶음, 면허번호는 뺌)
    private static final Pattern NUMBER = Pattern.compile(
            "(?<!\\d)(?<!-)(?<!- )\\d{6} ?- ?([0-9*](?: ?[0-9*]){6})(?!\\d)");

    // 뒷자리 글자들의 네모 찾기 (못 찾으면 빈 목록)
    public List<VisionResponse.Box> find(VisionResponse.FullText fullText) {
        StringBuilder text = new StringBuilder();                    // StringBuilder : 글자를 뒤에 계속 붙일 수 있는 통
        List<VisionResponse.Box> boxes = new ArrayList<>();          // 네모를 담을 목록
        for (VisionResponse.Word word : findWords(fullText)) {       // 단어를 하나씩 (950101)
            for (VisionResponse.Symbol symbol : word.symbols()) {    // 그 단어의 글자를 하나씩 (9, 5, 0...)
                text.append(symbol.text().length() == 1 ? symbol.text() : "?");  // 글자 붙이기 (한 칸짜리가 아니면 ?로)
                boxes.add(symbol.boundingBox());                     // 그 글자의 네모 담기
            }
            text.append(' ');                                        // 단어가 끝나면 빈칸 붙이기
            boxes.add(null);                                         // 빈칸은 네모가 없으니 null
        }
        return pickBoxes(text.toString(), boxes);                    // 다 모았으면 뒷자리 네모만 골라서 돌려주기
    }

    // 글자에서 뒷자리를 찾아 그 네모만 고르기 (없으면 빈 목록)
    private List<VisionResponse.Box> pickBoxes(String text, List<VisionResponse.Box> boxes){
        ArrayList<VisionResponse.Box> result = new ArrayList<>();
        Matcher match = NUMBER.matcher(text);   // 정규식 모양에 맞는것 찾기
        while (match.find()) {                                           // 주민번호를 찾을 때마다
            for (int i = match.start(1); i < match.end(1); i++) {        // 뒷자리 첫 번호부터 끝 번호까지 (1 = 첫 번째 괄호)
                if (boxes.get(i) != null) {                              // 빈칸은 네모가 없으니 건너뜀
                    result.add(boxes.get(i));                            // 같은 번호의 네모 담기
                }
            }
        }
        return result;
    }

    // 구글 답에서 단어만 전부 꺼내기
    // 예: [홍길동, 950101, -, 1234567]
    private List<VisionResponse.Word> findWords(VisionResponse.FullText fullText){
        return fullText.pages().stream()                                      // flastMap : 상자를 열어서 안에 든 것들을 한 줄로 늘어놓는 메서드
                .flatMap(page -> page.blocks().stream())                // 쪽 안의 덩어리들 꺼내기
                .flatMap(block -> block.paragraphs().stream())          // 덩어리 안의 문단들 꺼내기
                .flatMap(paragraph -> paragraph.words().stream())   // 문단 안의 단어들 꺼내기
                .toList();
    }
    // 구글 응답에서 꺼낸 FullText를 둘로 나눠 씀
    // - fullText.text()  : 글자만      → 이름·생년월일 찾기 (IdCardParser)
    // - fullText.pages() : 글자 + 위치 → 뒷자리 위치 찾기 (NumberFinder)
}


