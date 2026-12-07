package external.market.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import external.market.model.dto.ChannelDto;
import external.market.model.entity.ChannelEntity;
import external.market.model.repository.ChannelRepository;

import lombok.RequiredArgsConstructor;

//  텔레그램 채널 조회 ( 관리 화면 T6 텔레그램 공개 채널 )
@Service
@RequiredArgsConstructor
@Transactional
public class ChannelService {

    private final ChannelRepository channelRepository;

//  채널 전체 ( 번호 순서 )
    public List<ChannelDto> findAll(){

    //  1. DB 에서 전체
        List<ChannelEntity> channelEntities = channelRepository.findAllByOrderByChannelIdAsc();

    //  2. 엔티티 ==>> DTO
        List<ChannelDto> channelDtos = channelEntities.stream().map( ( entity ) -> { return ChannelDto.from( entity ); } ).toList();

        return channelDtos;
    }

}
