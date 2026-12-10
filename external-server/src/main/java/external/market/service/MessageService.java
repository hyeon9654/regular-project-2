package external.market.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import external.market.model.dto.MessageDto;
import external.market.model.entity.RunEntity;
import external.market.model.repository.MessageRepository;
import external.market.model.repository.RunRepository;

import lombok.RequiredArgsConstructor;

/*
    원문 저장

    [1] 텔레그램 수집이 읽은 글을 run ( 작업 회차 ) 한 줄과 함께 저장한다 ( IndicatorService 와 같은 순서 )
    [2] 이미 있는 글 ( 같은 source_key ) 은 넣지 않는다 ( 표에 unique 제약이 있다 )
        수집 범위가 앞 회차와 겹치므로 ( 아침은 앞 거래일 7시부터 , 점심 · 오후는 그날 7시부터 ) , 앞에서 모은 글이 다시 온다
    [3] 결과 ( run.status )
        실패      : 텔레그램이 그만 오라고 했거나 ( 429 ) 모든 채널을 못 읽음 ( 읽은 것까지는 저장한다 )
        자료 없음 : 새로 넣은 글이 없음
        성공      : 새 글을 하나 이상 넣음
*/

@Service
@RequiredArgsConstructor
public class MessageService {

    private final RunRepository runRepository;
    private final MessageRepository messageRepository;


//  [1] 회차와 글 저장
//  @Transactional : 안의 저장이 모두 되거나 , 하나라도 실패하면 모두 되돌린다
    @Transactional
    public Map<String,Object> save( LocalDateTime scheduledFor , boolean failed , List<MessageDto> dtoList ){

    //  1. 아직 없는 글만 고르기 ( 이번에 읽은 것 안에서 겹친 글도 한 번만 )
        List<MessageDto> newList = new ArrayList<>();
        List<String> keyList = new ArrayList<>();
        for( MessageDto dto : dtoList ){
            if( keyList.contains( dto.getSourceKey() ) ){ continue; }
            if( messageRepository.existsBySourceKey( dto.getSourceKey() ) ){ continue; }
            newList.add( dto );
            keyList.add( dto.getSourceKey() );
        }

    //  2. 결과 정하기
        String status = "성공";
        if( failed ){ status = "실패"; }
        else if( newList.size() == 0 ){ status = "자료 없음"; }

    //  3. 회차 한 줄 저장 ( 저장하면 run_id 가 정해진다 )
        RunEntity run = RunEntity.builder()
                .job( "텔레그램" )
                .scheduledFor( scheduledFor )
                .status( status )
                .build();
        runRepository.save( run );

    //  4. 새 글 저장 ( 어느 회차에 모았는지 run_id 를 함께 넣는다 )
        for( MessageDto dto : newList ){
            messageRepository.save( dto.toEntity( run.getRunId() ) );
        }

    //  5. 결과 ( 로그와 시험에서 본다 )
        Map<String,Object> result = new HashMap<>();
        result.put( "job" , "텔레그램" );
        result.put( "status" , status );
        result.put( "received" , dtoList.size() );     // 읽은 글 수
        result.put( "saved" , newList.size() );        // 새로 넣은 글 수
        return result;
    }

}
