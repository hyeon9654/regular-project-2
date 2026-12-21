package external.market.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import external.market.model.dto.ChannelDto;
import external.market.service.AnalystService;
import external.market.service.ChannelService;

import lombok.RequiredArgsConstructor;

/*
    텔레그램 채널 API ( 관리 화면 T6 텔레그램 공개 채널 )
    /api/staff/** 주소는 팀 SecurityConfig 에서 직원 ( STAFF ) 로그인만 들어온다
    그중 보기는 시황에 초대된 직원만 , 켜고 끄기 · 추가 · 삭제는 시황 관리자만 ( 아니면 403 )
*/

@RestController
@RequiredArgsConstructor
@RequestMapping ("/api/staff/market/channels")
public class ChannelController {

    private final ChannelService channelService;
    private final AnalystService analystService;

//  GET /api/staff/market/channels : 채널 전체
    @GetMapping ("")
    public ResponseEntity<List<ChannelDto>> findAll(){
        if( analystService.findUserId() == null ){ return ResponseEntity.status( HttpStatus.FORBIDDEN ).build(); }
        return ResponseEntity.ok( channelService.findAll() );
    }

//  PUT /api/staff/market/channels : 수집 켜고 끄기 ( 보내는 값 { channelId , active } , 관리자만 )
    @PutMapping ("")
    public ResponseEntity<Boolean> update( @RequestBody ChannelDto channelDto ){
        if( analystService.isAdmin() == false ){ return ResponseEntity.status( HttpStatus.FORBIDDEN ).build(); }
        return ResponseEntity.ok( channelService.update( channelDto ) );
    }

//  POST /api/staff/market/channels : 채널 추가 ( 보내는 값 { handle } , 새 채널은 수집하는 상태 , 관리자만 )
    @PostMapping ("")
    public ResponseEntity<Boolean> save( @RequestBody ChannelDto channelDto ){
        if( analystService.isAdmin() == false ){ return ResponseEntity.status( HttpStatus.FORBIDDEN ).build(); }
        return ResponseEntity.ok( channelService.save( channelDto ) );
    }

//  DELETE /api/staff/market/channels?channelId=3 : 채널 삭제 ( 이 채널에서 모은 글이 있으면 false , 그런 채널은 수집을 끈다 , 관리자만 )
    @DeleteMapping ("")
    public ResponseEntity<Boolean> delete( @RequestParam Long channelId ){
        if( analystService.isAdmin() == false ){ return ResponseEntity.status( HttpStatus.FORBIDDEN ).build(); }
        return ResponseEntity.ok( channelService.delete( channelId ) );
    }

}
