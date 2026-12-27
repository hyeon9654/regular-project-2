package external.credit;

import java.time.*;
import java.util.*;
import external.employee.RoleRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

/** Reuses the existing server1 CUSTOMER/STAFF routes and JWT/cookie/CSRF filter chain unchanged. */
@RestController
public class CreditIdentityController {
    private external.auth.DemoAccount demoAccounts;
    private external.employee.EmployeeRepository employees;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    void demoAccounts(external.auth.DemoAccount value){this.demoAccounts=value;}
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    void employees(external.employee.EmployeeRepository value){this.employees=value;}
    // 체험 ( 마스터 ) 계정의 여신 업무 : 기본은 막는다 , 켜도 체험 기간이 끝나면 다시 막힌다
    private boolean demoReview;
    @org.springframework.beans.factory.annotation.Autowired
    void demoReview(@org.springframework.beans.factory.annotation.Value("${credit.demo-review:false}") boolean value){this.demoReview=value;}
    private final CreditIdentityClient client;private final RoleRepository roles;
    public CreditIdentityController(CreditIdentityClient client,RoleRepository roles){this.client=client;this.roles=roles;}
    @PostMapping("/api/customer/credit/identity") public Map<String,Object> customer(Authentication auth){return client.resolve(identity(auth,"CUSTOMER"));}
    @PostMapping("/api/staff/credit/identity") public Map<String,Object> staff(Authentication auth){return client.resolve(identity(auth,"STAFF"));}
    @GetMapping("/api/customer/credit/contracts") public Object contracts(Authentication a){return client.finance(identity(a,"CUSTOMER"),CreditIdentityClient.Operation.CONTRACTS,null,null);}
    @PostMapping("/api/customer/credit/contracts/{id}/analyses") public Object analysis(Authentication a,@PathVariable UUID id,@RequestBody Map<String,Object> body){return client.finance(identity(a,"CUSTOMER"),CreditIdentityClient.Operation.ANALYSIS_REQUEST,id,body);}
    @GetMapping("/api/customer/credit/analyses/{id}") public Object analysisResult(Authentication a,@PathVariable UUID id){return client.finance(identity(a,"CUSTOMER"),CreditIdentityClient.Operation.ANALYSIS_RESULT,id,null);}
    @PostMapping("/api/customer/credit/party") public Object party(Authentication a){return client.finance(identity(a,"CUSTOMER"),CreditIdentityClient.Operation.PARTY,null,null);}
    @GetMapping("/api/customer/credit/applications") public Object applications(Authentication a){return client.finance(identity(a,"CUSTOMER"),CreditIdentityClient.Operation.APPLICATIONS,null,null);}
    @GetMapping("/api/customer/credit/applications/{id}") public Object application(Authentication a,@PathVariable UUID id){return client.finance(identity(a,"CUSTOMER"),CreditIdentityClient.Operation.APPLICATION,id,null);}
    @GetMapping("/api/customer/credit/applications/{id}/reviews") public Object reviews(Authentication a,@PathVariable UUID id){return client.finance(identity(a,"CUSTOMER"),CreditIdentityClient.Operation.REVIEWS,id,null);}
    @GetMapping("/api/customer/credit/contracts/{id}") public Object contract(Authentication a,@PathVariable UUID id){return client.finance(identity(a,"CUSTOMER"),CreditIdentityClient.Operation.CONTRACT,id,null);}
    @GetMapping("/api/customer/credit/contracts/{id}/{section}") public Object contractSection(Authentication a,@PathVariable UUID id,@PathVariable String section){
        var op=switch(section){case "invoices"->CreditIdentityClient.Operation.INVOICES;case "payments"->CreditIdentityClient.Operation.PAYMENTS;case "rates"->CreditIdentityClient.Operation.RATES;case "daily-interest"->CreditIdentityClient.Operation.DAILY_INTEREST;case "analyses"->CreditIdentityClient.Operation.ANALYSES;case "transactions"->CreditIdentityClient.Operation.TRANSACTIONS;default->throw new CreditIdentityClient.Failure(404,"NOT_FOUND");};
        return client.finance(identity(a,"CUSTOMER"),op,id,null);
    }
    @GetMapping("/api/staff/credit/contracts") public Object staffContracts(Authentication a){return client.finance(identity(a,"STAFF"),CreditIdentityClient.Operation.STAFF_CONTRACTS,null,null);}
    @GetMapping("/api/customer/credit/contracts/{id}/mandates") public Object mandates(Authentication a,@PathVariable UUID id){return client.finance(identity(a,"CUSTOMER"),CreditIdentityClient.Operation.MANDATES,id,null);}
    @GetMapping("/api/customer/credit/contracts/{id}/interest-credit-consent") public Object borrowStatus(Authentication a,@PathVariable UUID id){return client.finance(identity(a,"CUSTOMER"),CreditIdentityClient.Operation.BORROW_STATUS,id,null);}
    @GetMapping("/api/staff/credit/contracts/{id}") public Object staffContract(Authentication a,@PathVariable UUID id){return client.finance(identity(a,"STAFF"),CreditIdentityClient.Operation.STAFF_CONTRACT,id,null);}
    @GetMapping("/api/staff/credit/contracts/{id}/{section}") public Object staffSection(Authentication a,@PathVariable UUID id,@PathVariable String section){var op=switch(section){case "transactions"->CreditIdentityClient.Operation.STAFF_TRANSACTIONS;case "invoices"->CreditIdentityClient.Operation.STAFF_INVOICES;case "payments"->CreditIdentityClient.Operation.STAFF_PAYMENTS;case "extensions"->CreditIdentityClient.Operation.STAFF_EXTENSIONS;case "rates"->CreditIdentityClient.Operation.STAFF_RATES;default->throw new CreditIdentityClient.Failure(404,"NOT_FOUND");};return client.finance(identity(a,"STAFF"),op,id,null);}
    @GetMapping("/api/staff/credit/applications") public Object staffApplications(Authentication a){return client.finance(identity(a,"STAFF"),CreditIdentityClient.Operation.STAFF_APPLICATIONS,null,null);}
    @GetMapping("/api/staff/credit/applications/{id}") public Object staffApplication(Authentication a,@PathVariable UUID id){return client.finance(identity(a,"STAFF"),CreditIdentityClient.Operation.STAFF_APPLICATION,id,null);}
    @GetMapping("/api/staff/credit/applications/{id}/reviews") public Object staffReviews(Authentication a,@PathVariable UUID id){return client.finance(identity(a,"STAFF"),CreditIdentityClient.Operation.STAFF_REVIEWS,id,null);}
    @PostMapping("/api/customer/credit/contracts/{id}/{action}") public Object unavailableAction(Authentication a,@PathVariable UUID id,@PathVariable String action,@RequestBody(required=false) Map<String,Object> body){
        var op=switch(action){case "drawdowns"->CreditIdentityClient.Operation.DRAW;case "payments"->CreditIdentityClient.Operation.PAYMENT;case "activate"->CreditIdentityClient.Operation.ACTIVATE;case "otp"->CreditIdentityClient.Operation.OTP;default->throw new CreditIdentityClient.Failure(404,"NOT_FOUND");};
        return client.finance(identity(a,"CUSTOMER"),op,id,body);
    }
    @GetMapping("/api/customer/credit/applications/{id}/terms") public Object terms(Authentication a,@PathVariable UUID id){return client.finance(identity(a,"CUSTOMER"),CreditIdentityClient.Operation.TERMS,id,null);}
    @PostMapping("/api/customer/credit/applications/{id}/consents") public Object consent(Authentication a,@PathVariable UUID id,@RequestBody Map<String,Object> body){return client.finance(identity(a,"CUSTOMER"),CreditIdentityClient.Operation.CONSENT,id,body);}
    @PostMapping("/api/customer/credit/applications/{id}/otp/{action}") public Object agreementOtp(Authentication a,@PathVariable UUID id,@PathVariable String action,@RequestBody(required=false) Map<String,Object> body){
        var op=switch(action){case "challenges"->CreditIdentityClient.Operation.CHALLENGE;case "verify"->CreditIdentityClient.Operation.VERIFY;default->throw new CreditIdentityClient.Failure(404,"NOT_FOUND");};
        return client.finance(identity(a,"CUSTOMER"),op,id,body);
    }
    private boolean blockedDemo(String no){return demoAccounts.isListed(no)&&!(demoReview&&demoAccounts.isDemo(no));}
    CreditIdentityClient.Subject identity(Authentication auth,String expected){
        if(!(auth instanceof JwtAuthenticationToken token)||!auth.isAuthenticated())throw new CreditIdentityClient.Failure(401,"UNAUTHORIZED");
        var jwt=token.getToken();
        if(!expected.equals(jwt.getClaimAsString("role"))||auth.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_"+expected)))throw new CreditIdentityClient.Failure(403,"FORBIDDEN");
        final long id;try{String sub=jwt.getSubject();if(sub==null||!sub.matches("[1-9][0-9]{0,18}"))throw new IllegalArgumentException();id=Long.parseLong(sub);}catch(Exception e){throw new CreditIdentityClient.Failure(401,"UNAUTHORIZED");}
        if(jwt.getExpiresAt()==null||!jwt.getExpiresAt().isAfter(Instant.now()))throw new CreditIdentityClient.Failure(401,"UNAUTHORIZED");
        String grade=null;
        if(expected.equals("STAFF")){
            try{var role=roles.findNowRole(id,LocalDateTime.now()).orElseThrow();
                if(demoAccounts==null||employees==null)throw new IllegalStateException();
                var employee=employees.findById(id).orElseThrow();
                if(employee.getEmployeeNo()==null||employee.getEmployeeNo().isBlank()||blockedDemo(employee.getEmployeeNo()))throw new IllegalArgumentException();
                if(!"팀장".equals(role.getRole())&&!"사원".equals(role.getRole()))throw new IllegalArgumentException();
                grade=role.isLeader()?"TEAM_LEADER":"STAFF_MEMBER";
            }catch(Exception e){throw new CreditIdentityClient.Failure(403,"FORBIDDEN");}
        }
        return new CreditIdentityClient.Subject(id,expected,grade,jwt.getExpiresAt());
    }
    @ExceptionHandler(CreditIdentityClient.Failure.class) ResponseEntity<Map<String,String>> failure(CreditIdentityClient.Failure error){
        String message=switch(error.code){
            case "ACCOUNT_PASSWORD_REQUIRED" -> "계좌 비밀번호를 입력해 주세요.";
            case "ACCOUNT_PASSWORD_MISMATCH" -> "계좌 비밀번호가 일치하지 않습니다. 반복 오류 시 계좌 인증이 잠길 수 있습니다.";
            case "ACCOUNT_PASSWORD_LOCKED" -> "계좌 비밀번호 인증이 잠겨 있습니다. 잠금 정책에 따른 해제 후 이용해 주세요.";
            case "INSUFFICIENT_FUNDS" -> "연결 계좌의 잔액이 부족합니다.";
            case "CREDIT_BANK_UNCONFIRMED" -> "은행 인증 또는 거래 결과를 확인하지 못했습니다. 기존 거래 결과를 확인해 주세요.";
            case "CREDIT_COPY_UNCONFIRMED" -> "은행 거래의 원장 사본 반영을 확인하지 못했습니다. 새 거래를 만들지 말고 기존 거래 결과를 다시 조회해 주세요.";
            default -> "여신 요청을 처리하지 못했습니다. 현재 처리 상태를 확인해 주세요. 금융 거래는 새 요청을 만들지 말고 기존 거래 결과를 확인해 주세요.";
        };
        return ResponseEntity.status(error.status).body(Map.of("code",error.code,"message",message));
    }
}
