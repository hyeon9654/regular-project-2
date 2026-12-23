package external.rule;

import java.util.regex.Pattern;

// 글 속의 계좌번호 같은 긴 번호 가리기
public class TextHider {

    // 숫자가 10개 이상 이어진 곳 찾기 (사이에 - 하나씩은 괜찮음)
    private static final Pattern LONG_NUMBER =
            Pattern.compile("(?<!\\d)(?<!\\d-)\\d(?:-?\\d){9,}+");

    // 글 속 긴 번호를 가려서 돌려주기 (글, 받는 계좌번호, 고객 계좌번호)
    public static String hide(String text, String toAccountNo, String accountNo) {
        if (text == null) {                                              // 글이 없으면
            return "";                                                   // 빈 글 돌려주기
        }
        return LONG_NUMBER.matcher(text).replaceAll(found -> {   // 찾은 번호마다 바꿀 글 정하기
            String number = onlyNumber(found.group());           // 찾은 글에서 숫자만 남기기
            if (number.equals(onlyNumber(toAccountNo))) {        // 받는 계좌와 같으면
                return "(받는 계좌)";                             // 받는 계좌라고 적기
            }
            if (number.equals(onlyNumber(accountNo))) {          // 고객 계좌와 같으면
                return "(고객 계좌)";                             // 고객 계좌라고 적기
            }
            return "(가린 번호)";                                 // 나머지 긴 번호는 모두 가리기
        });
    }

    // 숫자만 남기기 (없으면 빈 글)
    private static String onlyNumber(String text) {
        return text == null ? "" : text.replaceAll("[^0-9]", "");        // 0~9가 아닌 글자 지우기
    }
}