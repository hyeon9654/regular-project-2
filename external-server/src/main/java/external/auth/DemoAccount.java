package external.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

// 발표용 체험 계정 (방문자 노트북엔 PC 인증서도, 등록된 폰도 없어서 둘 다 건너뜀)
// 사번과 끝나는 시각은 설정 파일에만 적는다 (코드에 사번을 박지 않음)
@Component
public class DemoAccount {

    private final String employeeNo;                // 체험 계정 사번 (비어 있으면 체험 계정 없음)
    private final LocalDateTime endTime;            // 이 시각부터는 체험 계정도 일반 직원처럼 검사 (null이면 꺼짐)

    public DemoAccount(@Value("${demo.employee-no:}") String employeeNo,   // 설정값 읽기 (안 적으면 빈 값)
                       @Value("${demo.end-time:}") String endTime) {       // 예: 2026-12-28T23:59
        this.employeeNo = employeeNo.trim();                                // 앞뒤 빈칸 빼기
        this.endTime = endTime.isBlank() ? null : LocalDateTime.parse(endTime.trim());  // 비었으면 null, 아니면 시각으로 바꾸기
    }

    // 이 사번이 지금 쓸 수 있는 체험 계정인지 (에러는 안 던지고 true/false로 답함)
    public boolean isDemo(String no) {
        if (employeeNo.isEmpty() || endTime == null) {      // 설정이 하나라도 비었으면 체험 계정 없음
            return false;
        }
        if (!employeeNo.equals(no)) {                       // 다른 사번이면 일반 직원
            return false;
        }
        return LocalDateTime.now().isBefore(endTime);       // 끝나는 시각 전일 때만 체험 계정
    }
}
