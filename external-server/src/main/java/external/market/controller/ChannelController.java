package external.market.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import external.market.model.dto.ChannelDto;
import external.market.service.ChannelService;

import lombok.RequiredArgsConstructor;

/*
    텔레그램 채널 API ( 관리 화면 T6 텔레그램 공개 채널 )
    /api/staff/** 주소는 팀 SecurityConfig 에서 직원 ( STAFF ) 로그인만 들어온다
*/

@RestController
@RequiredArgsConstructor
@RequestMapping ("/api/staff/market/channels")
public class ChannelController {

    private final ChannelService channelService;

//  GET /api/staff/market/channels : 채널 전체
    @GetMapping ("")
    public List<ChannelDto> findAll(){
        return channelService.findAll();
    }

//  PUT /api/staff/market/channels : 수집 켜고 끄기 ( 보내는 값 { channelId , active } )
    @PutMapping ("")
    public boolean update( @RequestBody ChannelDto channelDto ){
        return channelService.update( channelDto );
    }

//  POST /api/staff/market/channels : 채널 추가 ( 보내는 값 { handle } , 새 채널은 수집하는 상태 )
    @PostMapping ("")
    public boolean save( @RequestBody ChannelDto channelDto ){
        return channelService.save( channelDto );
    }

}
