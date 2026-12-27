package external.incident;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface IncidentRepository extends JpaRepository<IncidentEntity, Long> {
    String RELEASED_STAGE = "'오탐종결','홀딩해제','동결해제'";

    // Credit reads only: latest event per case, across every owned account; never changes FDS policy.
    @Query(value = """
            WITH owned AS (SELECT account_id FROM public.account WHERE member_id=:memberId),
            cases AS (
              SELECT i.case_id, p.stage FROM public.incident i
              JOIN public.transfer t USING(request_id) JOIN owned a USING(account_id)
              LEFT JOIN LATERAL (SELECT stage FROM public.progress WHERE case_id=i.case_id
                ORDER BY created_at DESC,event_id DESC LIMIT 1) p ON true
            )
            SELECT (SELECT count(*) FROM owned) AS "ownedAccountCount",
              (SELECT string_agg(account_id::text,',' ORDER BY account_id) FROM owned) AS "ownedAccountIds",
              count(*) FILTER(WHERE stage IS NULL) AS "missingStageCount",
              count(*) FILTER(WHERE stage IS NOT NULL AND stage NOT IN (
            """ + RELEASED_STAGE + """
              )) AS "unresolvedCount",
              (SELECT count(*) FROM public.transfer t JOIN owned a USING(account_id)
               WHERE t.status='처리중') AS "pendingCount"
            FROM cases
            """, nativeQuery = true)
    CreditRestrictionSummary creditRestrictions(@Param("memberId") long memberId);

    interface CreditRestrictionSummary {
        Long getOwnedAccountCount();
        String getOwnedAccountIds();
        Long getMissingStageCount();
        Long getUnresolvedCount();
        Long getPendingCount();
    }

    @Query(value = """
            SELECT t.request_id AS "requestId", a.member_id AS "memberId"
            FROM transfer t
            JOIN account a ON a.account_id = t.account_id
            WHERE t.request_no = :requestNo
            FOR UPDATE OF t
            """, nativeQuery = true)
    Optional<TransferOwnerRow> lockTransferRequest(@Param("requestNo") String requestNo);

    @Query(value = """
            SELECT t.request_id AS "requestId", a.member_id AS "memberId"
            FROM public.transfer t JOIN public.account a USING (account_id)
            WHERE t.request_no = :requestNo AND t.account_id = :accountId
              AND t.status = '처리중' AND t.result_tx_no IS NULL
            FOR UPDATE OF t
            """, nativeQuery = true)
    Optional<TransferOwnerRow> lockPendingTransfer(@Param("requestNo") String requestNo,
                                                  @Param("accountId") long accountId);

    @Query(value = """
            SELECT EXISTS (SELECT 1 FROM public.incident i JOIN public.transfer t USING (request_id)
                           WHERE t.request_no = :requestNo AND t.account_id = :accountId)
            """, nativeQuery = true)
    boolean existsForTransfer(@Param("requestNo") String requestNo, @Param("accountId") long accountId);

    @Query(value = """
            SELECT COALESCE((SELECT p.stage IN (
            """ + RELEASED_STAGE + """
            ) FROM public.incident i JOIN public.transfer t USING(request_id)
              JOIN public.progress p USING(case_id)
              WHERE t.request_no=:requestNo AND t.account_id=:accountId
              ORDER BY p.created_at DESC,p.event_id DESC LIMIT 1), false)
            """, nativeQuery = true)
    boolean releasedForTransfer(@Param("requestNo") String requestNo, @Param("accountId") long accountId);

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
    CaseRegistration reserveCase();

    interface CaseRegistration {
        Long getCaseId();
        LocalDateTime getCreatedAt();
    }

    @Modifying
    @Query(value = """
            INSERT INTO incident (case_id, case_no, request_id, detection_rule, risk_level, created_at, deadline)
            OVERRIDING SYSTEM VALUE
            VALUES (:caseId, :caseNo, :requestId, 'FDS-000', :riskLevel, :createdAt,
                    CASE WHEN :riskLevel = '고위험' THEN CAST(:createdAt AS timestamp) + INTERVAL '72 hours' END)
            """, nativeQuery = true)
    void insertMockIncident(@Param("caseId") Long caseId,
                            @Param("caseNo") String caseNo,
                            @Param("requestId") Long requestId,
                            @Param("riskLevel") String riskLevel,
                            @Param("createdAt") LocalDateTime createdAt);

    @Modifying
    @Query(value = """
            INSERT INTO public.incident
                (case_id, case_no, request_id, detection_rule, risk_level, created_at, deadline, assignee_id)
            OVERRIDING SYSTEM VALUE
            VALUES (:caseId, :caseNo, :requestId, 'FDS-V2-DEMO', :riskLevel, :createdAt, :deadline, (
                SELECT employee_id FROM (
                    SELECT employee_id, row_number() OVER (ORDER BY employee_id) AS position,
                           count(*) OVER () AS staff_count
                    FROM (
                        SELECT DISTINCT ON (employee_id) employee_id, role
                        FROM public.role WHERE valid_from <= CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul'
                        ORDER BY employee_id, valid_from DESC, version DESC
                    ) current_staff WHERE role='사원'
                ) staff WHERE position=mod(:caseId - 1, staff_count) + 1
            ))
            """, nativeQuery = true)
    void insertModelIncident(@Param("caseId") long caseId, @Param("caseNo") String caseNo,
                             @Param("requestId") long requestId, @Param("riskLevel") String riskLevel,
                             @Param("createdAt") LocalDateTime createdAt, @Param("deadline") LocalDateTime deadline);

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
