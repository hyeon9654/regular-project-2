package com.bank.external.common.log;

import com.bank.external.common.entity.BaseTime;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "request_log")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RequestLogEntity extends BaseTime {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)       // 번호는 DB가 1씩 늘려 줌
    private Long logId;

    @Column(nullable = false, unique = true, length = 36)
    private String requestId;       // 요청 번호 (UUID 36자)

    @Column(length = 45)
    private String sourceIp;        // 보낸 IP (IPv6까지 들어가는 길이)

    @Column(nullable = false, length = 10)
    private String httpMethod;      // GET, POST

    @Column(nullable = false, length = 200)
    private String path;            // 주소 (? 뒤는 빼고 저장)

    @Column(nullable = false)
    private int statusCode;         // 응답 코드 (200, 401 ...)

    @Column(nullable = false)
    private int timeMs;             // 걸린 시간 (ms)

    private Long memberId;          // 고객이면 채움
    private Long employeeId;        // 직원이면 채움

    // 모든 값 받는 생성자, 밖에서는 of()로만 만들기
    private RequestLogEntity(String requestId, String sourceIp, String httpMethod, String path,
                             int statusCode, int timeMs, Long memberId, Long employeeId) {
        this.requestId = requestId;     // 요청 번호
        this.sourceIp = sourceIp;       // 보낸 IP
        this.httpMethod = httpMethod;   // GET, POST
        this.path = path;               // 주소
        this.statusCode = statusCode;   // 응답 코드
        this.timeMs = timeMs;           // 걸린 시간
        this.memberId = memberId;       // 고객 번호
        this.employeeId = employeeId;   // 직원 번호
    }


    public static RequestLogEntity of(String requestId, String sourceIp, String httpMethod, String path
    , int statusCode, int timeMs, LoginPerson person){
        return new RequestLogEntity(requestId, sourceIp, httpMethod, path,
                statusCode, timeMs, person.memberId(), person.employeeId()); // 로그인한 사람은  LoginPerson에서 꺼냄
    }
}
