package com.bank.external.transfer;

import com.bank.external.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

// Spring 서버나 DB를 띄우지 않고 금액/유형과 객체 초기 상태만 검사한다.
class TransferEntityTest {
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

    @Test
    void acceptsBothAmountBoundariesAndScientificInteger() {
        String[] amounts = {"1", "999999999999999999", "1E+3"};
        for (String amount : amounts) {
            TransferEntity entity = new TransferEntity("RQ-TEST-2", 1L, "입금", new BigDecimal(amount));
            assertEquals(0, entity.getAmount().scale());
        }
    }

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
    void rejectsTransfersAndUnknownTypes() {
        String[] types = {"이체", "DEPOSIT", "", null};
        for (String type : types) {
            BusinessException error = assertThrows(BusinessException.class,
                    () -> new TransferEntity("RQ-TEST-4", 1L, type, BigDecimal.ONE));
            assertEquals(TransferErrorCode.INVALID_REQUEST_TYPE, error.getErrorCode());
        }
    }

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
