package external.market.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import external.market.model.dto.AnalystDto;
import external.market.service.AnalystService;

import lombok.RequiredArgsConstructor;

/*
    나의 시황 초대 여부 API ( 12-22 , 직원 웹 업무 화면의 시황 터미널 버튼 )
    /api/staff/** 주소는 팀 SecurityConfig 에서 직원 ( STAFF ) 로그인만 들어온다
    시황에 초대된 직원이면 사용자 번호와 권한 , 초대되지 않았으면 403 ( 다른 시황 API 와 같다 )
    403 일 때는 시황 관리자 "이름 ( 사번 )" 을 함께 보내서 , 직원 웹이 누구에게 초대를 부탁할지 안내한다
*/

@RestController
@RequiredArgsConstructor
@RequestMapping ("/api/staff/market/me")
public class AnalystController {

    private final AnalystService analystService;

//  GET /api/staff/market/me : 나의 시황 사용자 번호와 권한
    @GetMapping ("")
    public ResponseEntity<AnalystDto> findMe(){
        AnalystDto analystDto = analystService.findMe();
        if( analystDto == null ){
            AnalystDto admins = AnalystDto.builder().admins( analystService.findAdminNames() ).build();
            return ResponseEntity.status( HttpStatus.FORBIDDEN ).body( admins );
        }
        return ResponseEntity.ok( analystDto );
    }

}
