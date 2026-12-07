package com.bank.external.incident;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface IncidentRepository extends JpaRepository<IncidentEntity, Long> {
    @Query(value = """
            SELECT request_id
            FROM transfer
            WHERE request_no = :requestNo
            FOR UPDATE
            """, nativeQuery = true)
    Optional<Long> lockTransferRequest(@Param("requestNo") String requestNo);

    @Query(value = """
            SELECT case_no
            FROM incident
            WHERE request_id = :requestId
            ORDER BY case_id
            LIMIT 1
            """, nativeQuery = true)
    Optional<String> findExistingCaseNo(@Param("requestId") Long requestId);

    @Modifying
    @Query(value = """
            INSERT INTO incident (case_no, request_id, detection_rule, risk_level, created_at)
            VALUES (:caseNo, :requestId, 'MOCK_DETECTION', '저위험', LOCALTIMESTAMP)
            """, nativeQuery = true)
    void insertMockIncident(@Param("caseNo") String caseNo, @Param("requestId") Long requestId);

    @Query(value = """
            SELECT i.case_no AS "caseNo", i.created_at AS "createdAt",
                   i.deadline AS "deadline", t.status AS "status"
            FROM incident i
            JOIN transfer t ON t.request_id = i.request_id
            JOIN account a ON a.account_id = t.account_id
            WHERE a.member_id = :memberId
            ORDER BY i.created_at DESC, i.case_id DESC
            LIMIT :limit OFFSET :offset
            """, nativeQuery = true)
    List<IncidentListRow> findCustomerIncidents(@Param("memberId") Long memberId,
                                                @Param("limit") int limit,
                                                @Param("offset") long offset);

    interface IncidentListRow {
        String getCaseNo();
        LocalDateTime getCreatedAt();
        LocalDateTime getDeadline();
        String getStatus();
    }
}
