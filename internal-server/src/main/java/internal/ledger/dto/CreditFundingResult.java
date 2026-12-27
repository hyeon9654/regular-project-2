package internal.ledger.dto;
import java.util.*;
import java.math.BigDecimal;
public record CreditFundingResult(UUID operationId,UUID contractId,UUID partyId,long memberId,long accountId,String requestNo,String kind,String status,BigDecimal cashUsed,BigDecimal borrowed,BigDecimal paid,BigDecimal balanceAfter,java.time.Instant occurredAt,List<Map<String,Object>> legs,Map<String,Object> proof) {}
