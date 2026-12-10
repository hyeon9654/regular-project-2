package external.idcard.tool;

import external.idcard.IdCardInfo;
import external.idcard.IdType;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// 신분증 글자 나누기 (구글이 읽은 글자 → 이름·생년월일·발급일자)
@Component
public class IdCardParser {

    // 주민번호 모양: 앞 6자리 - 뒷자리 첫 글자(숫자, 가려졌으면 *)
    private static final Pattern BIRTH_NUMBER = Pattern.compile("(?<![\\d-])(\\d{6})\\s*-\\s*([0-9*])");  // Pattern: 정규식을 미리 준비해 둠
    // 이름 모양: 한글 2~4글자
    private static final Pattern NAME = Pattern.compile("[가-힣]{2,4}");
    // 날짜 모양: 2019.07.22 또는 2019. 7. 22
    private static final Pattern DATE = Pattern.compile("(\\d{4})\\s*\\.\\s*(\\d{1,2})\\s*\\.\\s*(\\d{1,2})");

    // 구글이 읽은 글자 → 읽은 값 (필요한 값을 하나라도 못 찾으면 빈 Optional)
    public Optional<IdCardInfo> read(String text, IdType idType) {
        if (text == null || text.isBlank()) {                       // 글자가 하나도 없음 (흰 종이 등)
            return Optional.empty();
        }
        if (!text.replace(" ", "").contains(idType.getTitle())) {  // 빈칸을 지운 글자에 고른 종류의 제목이 없으면 ("자동차 운전면허증"도 잡게)
            return Optional.empty();                               // 탭과 다른 신분증 → 서비스가 422
        }
        List<String> lines = List.of(text.split("\n"));       // 한 덩어리 → 줄마다 한 칸
        int birthLine = findBirthLine(lines);                       // 1. 주민번호 줄 찾기
        if (birthLine < 0) {
            return Optional.empty();
        }
        String name = findName(lines, birthLine);                   // 2. 그 위 줄에서 이름
        LocalDate birthDate = makeBirthDate(lines.get(birthLine));  // 3. 그 줄에서 생년월일
        LocalDate issueDate = idType == IdType.DRIVER ? findIssueDate(lines) : null;  // 4. 운전면허증만 발급일자

        if (name == null || birthDate == null) {                    // 이름·생년월일은 둘 다 꼭 있어야 함
            return Optional.empty();
        }
        if (idType == IdType.DRIVER && issueDate == null) {         // 운전면허증인데 발급일자 없음
            return Optional.empty();
        }
        return Optional.of(new IdCardInfo(idType, name, birthDate, issueDate));
    }

    // 주민번호가 있는 줄 번호 찾기 (없으면 -1)
    private int findBirthLine(List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            if (BIRTH_NUMBER.matcher(lines.get(i)).find()) {        // 이 줄에 주민번호 모양이 있으면
                return i;                                           // 그 줄 번호
            }
        }
        return -1;                                                  // 끝까지 없음
    }

    // 그 줄의 주민번호로 생년월일 만들기 (날짜가 안 되면 null)
    private LocalDate makeBirthDate(String line) {
        Matcher match = BIRTH_NUMBER.matcher(line);                 // Matcher: 정규식에 맞는 부분을 꺼내 줌
        if (!match.find()) {
            return null;
        }
        String front = match.group(1);                              // 앞 6자리 (YYMMDD)
        char backFirst = match.group(2).charAt(0);                  // 뒷자리 첫 글자 (나머지 뒷자리는 아예 안 읽음)
        int yy = Integer.parseInt(front.substring(0, 2));           // 연도 두 자리
        int month = Integer.parseInt(front.substring(2, 4));        // 월
        int day = Integer.parseInt(front.substring(4, 6));          // 일
        try {
            return LocalDate.of(findCentury(backFirst, yy) + yy, month, day);  // 예: 1900 + 95 → 1995-01-01
        } catch (DateTimeException error) {                         // 13월 같은 없는 날짜 (잘못 읽음)
            return null;
        }
    }

    // 뒷자리 첫 글자로 1900년대·2000년대 정하기
    private int findCentury(char backFirst, int yy) {
        if ("1256".indexOf(backFirst) >= 0) {                       // 1·2(내국인), 5·6(외국인) → 1900년대
            return 1900;
        }
        if ("3478".indexOf(backFirst) >= 0) {                       // 3·4(내국인), 7·8(외국인) → 2000년대
            return 2000;
        }
        return yy > LocalDate.now().getYear() % 100 ? 1900 : 2000;  // *로 가려짐: 올해 두 자리(26)보다 크면 1900년대
    }

    // 주민번호 줄 바로 위 줄에서 이름 찾기 (없으면 null)
    private String findName(List<String> lines, int birthLine) {
        if (birthLine < 1) {                                        // 주민번호가 첫 줄이거나 못 찾음(-1) → 위 줄이 없음
            return null;
        }
        String line = lines.get(birthLine - 1)                      // 바로 위 줄
                .replaceAll("\\(.*?\\)", "")                        // (洪吉東) 같은 괄호와 한자 지우기
                .replace(" ", "");                                  // 빈칸 지우기 ("홍 길 동" → "홍길동")
        return NAME.matcher(line).matches() ? line : null;          // 줄 전체가 한글 2~5글자일 때만 이름으로 인정
    }

    // 발급일자 찾기: 오늘보다 앞선 날짜 중 마지막 것 (~가 있는 적성검사 기간 줄은 뺌)
    private LocalDate findIssueDate(List<String> lines) {
        LocalDate last = null;                                      // 지금까지 찾은 마지막 날짜
        for (String line : lines) {
            if (line.contains("~")) {                               // "2028.01.01~2028.12.31" 같은 기간 줄은 건너뜀
                continue;
            }
            Matcher match = DATE.matcher(line);
            while (match.find()) {                                  // 한 줄에 날짜가 여러 개일 수도 있어서 while
                try {
                    LocalDate date = LocalDate.of(Integer.parseInt(match.group(1)),   // 연
                            Integer.parseInt(match.group(2)),                         // 월
                            Integer.parseInt(match.group(3)));                        // 일
                    if (!date.isAfter(LocalDate.now())) {           // 미래 날짜(적성검사 기한)는 발급일이 아님
                        last = date;
                    }
                } catch (DateTimeException error) {                 // 없는 날짜(잘못 읽음)는 건너뜀
                }
            }
        }
        return last;
    }
}