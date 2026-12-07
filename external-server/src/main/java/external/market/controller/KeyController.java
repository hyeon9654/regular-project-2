package external.market.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import external.market.model.dto.KeyDto;
import external.market.service.KeyService;

import lombok.RequiredArgsConstructor;

/*
    인증키 등록 여부 API ( 관리 화면 T6 키 등록 )
    /api/staff/** 주소는 팀 SecurityConfig 에서 직원 ( STAFF ) 로그인만 들어온다
    키 값은 보내지 않는다 ( 등록 여부만 )
*/

@RestController
@RequiredArgsConstructor
@RequestMapping ("/api/staff/market/keys")
public class KeyController {

    private final KeyService keyService;

//  GET /api/staff/market/keys : 키 3개의 등록 여부
    @GetMapping ("")
    public List<KeyDto> findAll(){
        return keyService.findAll();
    }

}
