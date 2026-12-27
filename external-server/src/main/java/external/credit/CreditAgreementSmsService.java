package external.credit;
import external.queue.*;
import external.member.dto.MyInfoResponse;
import external.sms.SmsSender;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

@Service
public class CreditAgreementSmsService {
    public record Request(long memberSubject,UUID partyId,UUID applicationId,UUID conditionsVersion,UUID challengeId,String purpose,String code){@Override public String toString(){return "AgreementSmsRequest[redacted]";}}
    private final Optional<LedgerQueue> queue;private final Optional<SmsSender> sender;private final Environment env;
    public CreditAgreementSmsService(Optional<LedgerQueue> queue,Optional<SmsSender> sender,Environment env){this.queue=queue;this.sender=sender;this.env=env;}
    public Map<String,String> send(Request r){
        if(!"true".equals(env.getProperty("credit.platform.sms-enabled","false")))throw new CreditIdentityClient.Failure(503,"CREDIT_SMS_DISABLED");
        if(r==null||r.memberSubject()<=0||r.partyId()==null||r.applicationId()==null||r.conditionsVersion()==null||r.challengeId()==null||r.purpose()==null||!Set.of("FINK_CREDIT_AGREEMENT","FINK_CREDIT_EXTENSION").contains(r.purpose())||r.code()==null||!r.code().matches("[0-9]{6}"))throw new CreditIdentityClient.Failure(400,"INVALID_INPUT");
        try{
            var profile=queue.orElseThrow().ask(QueueTypes.FIND_PROFILE,r.memberSubject(),null,MyInfoResponse.class);
            if(profile==null||profile.memberNo()==null||profile.memberNo().isBlank()||profile.phone()==null||!profile.phone().replace("-", "").matches("01[0-9]{8,9}"))throw new IllegalStateException();
            sender.orElseThrow().sendCreditAgreement(profile.phone(),"[Fink!] 여신 "+(r.purpose().equals("FINK_CREDIT_EXTENSION")?"연장 약정":"약정")+" 인증번호 ["+r.code()+"]를 입력해 주세요.");
            return Map.of("challengeId",r.challengeId().toString(),"deliveryState","ACCEPTED");
        }catch(Exception ignored){throw new CreditIdentityClient.Failure(503,"CREDIT_SMS_UNCONFIRMED");}
    }
}
