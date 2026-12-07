package com.bank.external.incident;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface IncidentRepository extends JpaRepository<IncidentEntity, Long> {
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
