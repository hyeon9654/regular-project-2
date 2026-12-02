package com.bank.external.transfer;

import com.bank.external.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

// Spring 서버나 DB를 띄우지 않고 금액/유형과 객체 초기 상태만 검사한다.
class TransferEntityTest {
    // 생성 직후에는 초기 상태와 시각만 설정되고, DB가 부여할 ID와 원장 결과 번호는 비어 있다.
    @Test
    void depositAndWithdrawalRemainProcessingWithoutLedgerResult() {
        String[] types = {"입금", "출금"};
        for (String type : types) {
            TransferEntity entity = new TransferEntity("RQ-TEST-1", 1L, type, new BigDecimal("1000.00"));
            assertEquals(new BigDecimal("1000"), entity.getAmount());
            assertEquals(type, entity.getRequestType());
            assertEquals("처리중", entity.getStatus());
            assertNotNull(entity.getCreatedAt());
            assertNull(entity.getRequestId());
            assertNull(entity.getResultTxNo());
            assertNull(entity.getToAccountNo());
        }
    }

    // 1원과 18자리 최댓값을 모두 허용한다. 1E+3도 숫자 값이 1000이므로 허용한다.
    @Test
    void acceptsBothAmountBoundariesAndScientificInteger() {
        String[] amounts = {"1", "999999999999999999", "1E+3"};
        for (String amount : amounts) {
            TransferEntity entity = new TransferEntity("RQ-TEST-2", 1L, "입금", new BigDecimal(amount));
            assertEquals(0, entity.getAmount().scale());
        }
    }

    // assertThrows는 던져진 예외를 돌려준다. 예외 안의 오류 코드까지 비교해 거절 사유를 확인한다.
    @Test
    void rejectsZeroNegativeFractionAndOverflowWithoutRounding() {
        String[] amounts = {"0", "-1", "0.1", "1.01", "999999999999999999.1", "1000000000000000000"};
        for (String amount : amounts) {
            BusinessException error = assertThrows(BusinessException.class,
                    () -> new TransferEntity("RQ-TEST-3", 1L, "출금", new BigDecimal(amount)));
            assertEquals(TransferErrorCode.INVALID_AMOUNT, error.getErrorCode());
        }
        BusinessException error = assertThrows(BusinessException.class,
                () -> new TransferEntity("RQ-TEST-3", 1L, "출금", null));
        assertEquals(TransferErrorCode.INVALID_AMOUNT, error.getErrorCode());
    }

    @Test
    void rejectsInterbankTransfersAndUnknownTypes() {
        String[] types = {"타행이체", "DEPOSIT", "", null};
        for (String type : types) {
            BusinessException error = assertThrows(BusinessException.class,
                    () -> new TransferEntity("RQ-TEST-4", 1L, type, BigDecimal.ONE));
            assertEquals(TransferErrorCode.INVALID_REQUEST_TYPE, error.getErrorCode());
        }
    }

    // 요청번호가 빈 값인 경우와 최대 길이 경계를 함께 확인한다. 30자는 허용되고 31자는 거절된다.
    @Test
    void recipientAccountNumberIsOnlyForInternalTransfer() {
        TransferEntity transfer = new TransferEntity("RQ-TEST-1", 1L, "이체", BigDecimal.TEN, "010-1234");
        assertEquals("010-1234", transfer.getToAccountNo());
        for (String accountNo : new String[]{null, "", "010-AB", "123456789012345678901"}) {
            BusinessException error = assertThrows(BusinessException.class,
                    () -> new TransferEntity("RQ-TEST-1", 1L, "이체", BigDecimal.TEN, accountNo));
            assertEquals(TransferErrorCode.INVALID_TO_ACCOUNT_NO, error.getErrorCode());
        }
        BusinessException error = assertThrows(BusinessException.class,
                () -> new TransferEntity("RQ-TEST-1", 1L, "입금", BigDecimal.TEN, "010-1234"));
        assertEquals(TransferErrorCode.INVALID_TO_ACCOUNT_NO, error.getErrorCode());
    }

    // 요청번호가 빈 값인 경우와 최대 길이 경계를 함께 확인한다. 30자는 허용되고 31자는 거절된다.
    @Test
    void rejectsInvalidRequestNumbers() {
        String[] numbers = {null, "", "   ", "1234567890123456789012345678901"};
        for (String number : numbers) {
            BusinessException error = assertThrows(BusinessException.class,
                    () -> new TransferEntity(number, 1L, "입금", BigDecimal.ONE));
            assertEquals(TransferErrorCode.INVALID_REQUEST_NO, error.getErrorCode());
        }
        assertDoesNotThrow(() -> new TransferEntity("123456789012345678901234567890", 1L, "입금", BigDecimal.ONE));
    }

    @Test
    void rejectsMissingAndNonPositiveAccountIds() {
        Long[] ids = {null, 0L, -1L};
        for (Long id : ids) {
            BusinessException error = assertThrows(BusinessException.class,
                    () -> new TransferEntity("RQ-TEST-5", id, "입금", BigDecimal.ONE));
            assertEquals(TransferErrorCode.INVALID_ACCOUNT_ID, error.getErrorCode());
        }
    }
}
