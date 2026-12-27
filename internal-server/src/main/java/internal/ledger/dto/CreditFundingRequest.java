package internal.ledger.dto;
import java.util.Map;
public record CreditFundingRequest(Map<String,String> payload,String signatureBase64,String keyId) {
 public record Mandate(Map<String,String> payload,String signatureBase64,String keyId,String password){@Override public String toString(){return "Mandate[redacted]";}}
 public record Revocation(java.util.UUID mandateId,String signatureBase64,String keyId){}
}
