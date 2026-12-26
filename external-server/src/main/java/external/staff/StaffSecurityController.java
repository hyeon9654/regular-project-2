package external.staff;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import external.staff.dto.SecurityViewDto;
import lombok.RequiredArgsConstructor;

/*
    S12 접속 기록 · 감사 로그 API ( 직원 웹 /pcs , 팀장 )
*/
@RestController
@RequiredArgsConstructor
@RequestMapping ("/api/staff/security")
public class StaffSecurityController {

    private final StaffSecurityService staffSecurityService;

//  GET /api/staff/security?date=2026.11.26 : 날짜가 없으면 감사 로그가 있는 마지막 날 , 팀장이 아니면 403
    @GetMapping ("")
    public ResponseEntity<SecurityViewDto> find( @RequestParam( required = false ) String date ){
        return ResponseEntity.ok( staffSecurityService.find( date ) );
    }
}
