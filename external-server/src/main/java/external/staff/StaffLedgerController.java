package external.staff;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import external.staff.dto.LedgerViewDto;
import lombok.RequiredArgsConstructor;

/*
    S11 거래내역 조회 API ( 직원 웹 /ledger )
    /api/staff/** 는 팀 SecurityConfig 에서 직원 ( STAFF ) 토큰만 들어오고 , 서비스가 지금 직급을 한 번 더 본다
*/
@RestController
@RequiredArgsConstructor
@RequestMapping ("/api/staff/ledger")
public class StaffLedgerController {

    private final StaffLedgerService staffLedgerService;

//  GET /api/staff/ledger?from=2026.11.26&to=2026.11.26&accountNo=110&type=입금 : 조건은 모두 없어도 된다
//  모양이 틀린 날짜 , 31일 넘는 기간 , 모르는 유형은 400 ( INVALID_INPUT )
    @GetMapping ("")
    public ResponseEntity<LedgerViewDto> find( @RequestParam( required = false ) String from ,
                                               @RequestParam( required = false ) String to ,
                                               @RequestParam( required = false ) String accountNo ,
                                               @RequestParam( required = false ) String type ,
                                               @RequestParam( defaultValue = "false" ) boolean detectedOnly ){
        return ResponseEntity.ok( staffLedgerService.find( from , to , accountNo , type , detectedOnly ) );
    }
}
