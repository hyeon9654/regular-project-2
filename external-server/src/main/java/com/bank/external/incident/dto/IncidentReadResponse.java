package com.bank.external.incident.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@AllArgsConstructor
public class IncidentReadResponse {
    private final String caseNo;
    private final LocalDateTime createdAt;
    private final LocalDateTime deadline;
    private final String status;
}
