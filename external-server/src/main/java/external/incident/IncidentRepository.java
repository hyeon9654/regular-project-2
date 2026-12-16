package external.incident;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface IncidentRepository extends JpaRepository<IncidentEntity, Long> {
    @Query(value = """
            SELECT t.request_id AS "requestId", a.member_id AS "memberId"
            FROM transfer t
            JOIN account a ON a.account_id = t.account_id
            WHERE t.request_no = :requestNo
            FOR UPDATE OF t
            """, nativeQuery = true)
    Optional<TransferOwnerRow> lockTransferRequest(@Param("requestNo") String requestNo);

    interface TransferOwnerRow {
        Long getRequestId();
        Long getMemberId();
    }

    @Query(value = """
            SELECT case_no
            FROM incident
            WHERE request_id = :requestId
            ORDER BY case_id
            LIMIT 1
            """, nativeQuery = true)
    Optional<String> findExistingCaseNo(@Param("requestId") Long requestId);

    @Query(value = """
            SELECT nextval(pg_get_serial_sequence('public.incident', 'case_id')) AS "caseId",
                   LOCALTIMESTAMP AS "createdAt"
            """, nativeQuery = true)
    MockCaseRegistration reserveMockCase();

    interface MockCaseRegistration {
        Long getCaseId();
        LocalDateTime getCreatedAt();
    }

    @Modifying
    @Query(value = """
            INSERT INTO incident (case_id, case_no, request_id, detection_rule, risk_level, created_at, deadline)
            OVERRIDING SYSTEM VALUE
            VALUES (:caseId, :caseNo, :requestId, :rule, :riskLevel, :createdAt,
                    CAST(:createdAt AS timestamp) + INTERVAL '72 hours')
            """, nativeQuery = true)
    void insertDetection(@Param("caseId") Long caseId,
                            @Param("caseNo") String caseNo,
                            @Param("requestId") Long requestId,
                            @Param("rule") String rule,
                            @Param("riskLevel") String riskLevel,
                            @Param("createdAt") LocalDateTime createdAt);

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
