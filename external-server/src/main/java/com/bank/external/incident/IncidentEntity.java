package com.bank.external.incident;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "incident")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IncidentEntity {
    @Id
    @Column(name = "case_id")
    private Long caseId;
}
