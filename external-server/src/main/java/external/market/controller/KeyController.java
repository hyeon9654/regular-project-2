package external.market.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import external.market.model.dto.KeyDto;
import external.market.service.AnalystService;
import external.market.service.KeyService;

import lombok.RequiredArgsConstructor;

/*
    인증키 등록 여부 API ( 관리 화면 T6 키 등록 )
    /api/staff/** 주소는 팀 SecurityConfig 에서 직원 ( STAFF ) 로그인만 들어온다
    그중 시황에 초대되지 않은 직원 ( market.analyst 에 사번이 없음 ) 은 403 으로 돌려보낸다
    키 값은 보내지 않는다 ( 등록 여부만 )
*/

@RestController
@RequiredArgsConstructor
@RequestMapping ("/api/staff/market/keys")
public class KeyController {

    private final KeyService keyService;
    private final AnalystService analystService;

//  GET /api/staff/market/keys : 키 3개의 등록 여부
    @GetMapping ("")
    public ResponseEntity<List<KeyDto>> findAll(){
        if( analystService.findUserId() == null ){ return ResponseEntity.status( HttpStatus.FORBIDDEN ).build(); }
        return ResponseEntity.ok( keyService.findAll() );
    }

}
