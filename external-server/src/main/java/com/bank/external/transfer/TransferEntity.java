package com.bank.external.transfer;

import com.bank.external.common.exception.BusinessException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/*
 * 사용자 제공 transfer 시트 기준의 임시 매핑.
 * 최종 DDL 검증 전이며, account_id의 실제 FK는 추후 대조한다.
 * Fink-테이블-정의서.pdf 6~7쪽과 시트의 차이:
 * - PDF는 requested_at, 시트는 created_at을 사용한다. 현재는 승인된 시트를 따른다.
 * - PDF에만 있는 to_bank는 현재 시트 매핑에 추가하지 않는다.
 * - result_tx_no는 서버2에서 반환한 DB2 원장 거래번호다. 이체의 대표 번호 계약은 팀과 확인한다.
 * 입금·출금과 Fink 내부 계좌 간 이체를 처리하는 요청 매핑이다.
 */
// @Entity는 JPA 관리 대상, @Table은 DB1의 실제 테이블 이름을 지정한다.
@Entity
@Table(name = "transfer")
// @Getter는 각 필드를 읽는 메서드를 생성한다.
@Getter
// 새로운 개념: JPA용 기본 생성자를 protected로 생성한다. 기존 DeviceEntity와 같은 방식이다.
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TransferEntity {

    // static 상수는 JPA 컬럼이 아니다. 시트와 PDF에서 확인한 문자열만 사용한다.
    public static final String DEPOSIT = "입금";
    public static final String WITHDRAWAL = "출금";
    public static final String TRANSFER = "이체";
    public static final String PROCESSING = "처리중";
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999999999");

    // requestId는 DB가 행을 저장할 때 부여하는 내부 기본 키다.
    // @Id는 기본 키, IDENTITY는 INSERT 때 DB가 번호를 발급한다는 뜻이다. @Column은 필드와 열을 연결한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "request_id")
    private Long requestId;

    // requestNo는 API 요청을 구분하는 문자열이다. 매핑에서는 최대 30자와 유일성을 지정한다.
    @Column(name = "request_no", nullable = false, unique = true, length = 30)
    private String requestNo;

    // 계좌 Entity 없이 식별자만 보관한다. 이 매핑 자체가 FK나 소유권을 검증하지는 않는다.
    @Column(name = "account_id", nullable = false)
    private Long accountId;

    // 서비스·시황 DB1에는 고객이 요청한 유형을 기록한다. 이체는 서버2에서 두 원장 행으로 처리한다.
    @Column(name = "request_type", nullable = false, length = 10)
    private String requestType;

    // 새로운 개념: BigDecimal은 십진수 금액을 정확하게 표현한다.
    // precision은 전체 18자리, scale은 소수 0자리다. 양수·정수 입력 검증은 별도로 구현한다.
    @Column(name = "amount", nullable = false, precision = 18, scale = 0)
    private BigDecimal amount;

    // 기존 컬럼을 유지한다. PDF 기준으로 입금·출금에서는 비워 두는 수신 계좌번호다.
    @Column(name = "to_account_no", length = 30)
    private String toAccountNo;

    // PDF와 시트에서 확인한 상태는 처리중·완료·거절이다. 원장 처리 전 완료로 기록하지 않는다.
    @Column(name = "status", nullable = false, length = 10)
    private String status;

    // 서버2가 확정한 원장 거래번호다. 처리 중에는 NULL을 허용한다.
    @Column(name = "result_tx_no", length = 30)
    private String resultTxNo;

    // LocalDateTime은 시간대 없는 날짜·시간이며, 생성자에서 요청 생성 시각을 설정한다.
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    // 처리중에는 null이며, DB1이 완료 또는 거절을 기록하는 시점에 채운다.
    @Column(name = "processed_at")
    private LocalDateTime processedAt;

    // DB에 저장할 수 있는 요청 객체만 만든다. 실제 원장 거래나 DB INSERT는 실행하지 않는다.
    public TransferEntity(String requestNo, Long accountId, String requestType, BigDecimal amount) {
        this(requestNo, accountId, requestType, amount, null);
    }

    public TransferEntity(String requestNo, Long accountId, String requestType, BigDecimal amount,
                          String toAccountNo) {
        validateRequest(requestNo, accountId, requestType, amount, toAccountNo);
        this.requestNo = requestNo;
        this.accountId = accountId;
        this.requestType = requestType;
        // 소수 부분이 0인 금액(예: 1000.00)은 검증 후 정수 단위로 정규화한다.
        this.amount = amount.setScale(0);
        this.toAccountNo = toAccountNo;
        this.status = PROCESSING;
        this.createdAt = LocalDateTime.now();
        // 원장 결과 번호와 DB1 확정 시각은 처리 전까지 비워 둔다.
    }

    // 생성자와 Service가 같은 규칙을 쓴다. Service에서는 객체를 생성하기 전에 입력만 검사한다.
    public static void validateRequest(String requestNo, Long accountId, String requestType, BigDecimal amount) {
        validateRequest(requestNo, accountId, requestType, amount, null);
    }

    // 생성자와 Service가 같은 규칙을 쓴다. Service에서는 객체를 생성하기 전에 입력만 검사한다.
    public static void validateRequest(String requestNo, Long accountId,
                                       String requestType, BigDecimal amount, String toAccountNo) {
        if (requestNo == null || requestNo.isBlank() || !requestNo.equals(requestNo.strip()) || requestNo.length() > 30) {
            throw new BusinessException(TransferErrorCode.INVALID_REQUEST_NO);
        }
        if (accountId == null || accountId <= 0) {
            throw new BusinessException(TransferErrorCode.INVALID_ACCOUNT_ID);
        }
        if (!DEPOSIT.equals(requestType) && !WITHDRAWAL.equals(requestType) && !TRANSFER.equals(requestType)) {
            throw new BusinessException(TransferErrorCode.INVALID_REQUEST_TYPE);
        }
        // compareTo 결과가 음수면 기준보다 작고, 양수면 기준보다 크다.
        // 뒤쪽 0을 지운 뒤 scale이 0보다 크면 소수 자리가 남는다. 1.00은 통과하고 1.01은 거절한다.
        if (amount == null || amount.compareTo(BigDecimal.ONE) < 0
                || amount.compareTo(MAX_AMOUNT) > 0 || amount.stripTrailingZeros().scale() > 0) {
            throw new BusinessException(TransferErrorCode.INVALID_AMOUNT);
        }
        if (TRANSFER.equals(requestType)) {
            // Fink 계좌번호의 최대 길이는 20자다. 하이픈이 있으면 원본 형식 그대로 전달한다.
            if (toAccountNo == null || toAccountNo.length() > 20 || !toAccountNo.matches("[0-9]+(-[0-9]+)*")) {
                throw new BusinessException(TransferErrorCode.INVALID_TO_ACCOUNT_NO);
            }
        } else if (toAccountNo != null) {
            throw new BusinessException(TransferErrorCode.INVALID_TO_ACCOUNT_NO);
        }
    }
}
