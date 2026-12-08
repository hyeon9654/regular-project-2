package external.market.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import external.market.model.dto.MessageDto;
import external.market.model.entity.MessageEntity;
import external.market.model.entity.RunEntity;
import external.market.model.repository.MessageRepository;
import external.market.model.repository.RunRepository;

/*
    원문 저장 시험 ( DB 대신 mock 저장소 )
*/

class MessageServiceTest {

    private static final LocalDateTime TIME = LocalDateTime.of( 2026 , 12 , 8 , 7 , 0 );

    private final RunRepository runRepository = mock( RunRepository.class );
    private final MessageRepository messageRepository = mock( MessageRepository.class );
    private final MessageService messageService = new MessageService( runRepository , messageRepository );

    @BeforeEach
    void setUp(){
    //  run 을 저장하면 DB 처럼 회차 번호 30 을 붙여 준다
        when( runRepository.save( any( RunEntity.class ) ) ).thenAnswer( invocation -> {
            RunEntity run = invocation.getArgument( 0 );
            ReflectionTestUtils.setField( run , "runId" , 30L );
            return run;
        } );
    }

//  채널 1 의 글 하나
    private MessageDto message( String sourceKey , String body ){
        return MessageDto.builder()
                .channelId( 1L )
                .sourceKey( sourceKey )
                .body( body )
                .postedAt( LocalDateTime.of( 2026 , 12 , 8 , 6 , 30 ) )
                .build();
    }

    @Test
    @DisplayName ("이미 있는 글과 이번에 두 번 읽은 글은 한 번만 , 새 글을 회차 번호와 함께 저장한다")
    void saveNewOnly(){
        when( messageRepository.existsBySourceKey( "alpha/10" ) ).thenReturn( true );

        Map<String,Object> result = messageService.save( TIME , false , List.of(
                message( "alpha/10" , "앞에서 모은 글" ) ,
                message( "alpha/11" , "새 글" ) ,
                message( "alpha/11" , "새 글" ) ) );

        assertEquals( "성공" , result.get( "status" ) );
        assertEquals( 3 , result.get( "received" ) );
        assertEquals( 1 , result.get( "saved" ) );

    //  회차 한 줄
        ArgumentCaptor<RunEntity> runCaptor = ArgumentCaptor.forClass( RunEntity.class );
        verify( runRepository ).save( runCaptor.capture() );
        assertEquals( "텔레그램" , runCaptor.getValue().getJob() );
        assertEquals( TIME , runCaptor.getValue().getScheduledFor() );
        assertEquals( "성공" , runCaptor.getValue().getStatus() );

    //  새 글 한 줄 ( 회차 번호 30 )
        ArgumentCaptor<MessageEntity> captor = ArgumentCaptor.forClass( MessageEntity.class );
        verify( messageRepository , times( 1 ) ).save( captor.capture() );
        assertEquals( 30L , captor.getValue().getRunId() );
        assertEquals( 1L , captor.getValue().getChannelId() );
        assertEquals( "alpha/11" , captor.getValue().getSourceKey() );
        assertEquals( "새 글" , captor.getValue().getBody() );
    }

    @Test
    @DisplayName ("텔레그램이 막았으면 실패 , 읽은 것까지는 저장한다")
    void failedKeepsRows(){
        Map<String,Object> result = messageService.save( TIME , true , List.of( message( "alpha/11" , "새 글" ) ) );

        assertEquals( "실패" , result.get( "status" ) );
        assertEquals( 1 , result.get( "saved" ) );
        verify( messageRepository , times( 1 ) ).save( any( MessageEntity.class ) );
    }

    @Test
    @DisplayName ("새 글이 없으면 자료 없음 , 회차 한 줄만 남긴다")
    void nothingNew(){
        Map<String,Object> result = messageService.save( TIME , false , List.of() );

        assertEquals( "자료 없음" , result.get( "status" ) );
        assertEquals( 0 , result.get( "saved" ) );
        verify( runRepository ).save( any( RunEntity.class ) );
        verify( messageRepository , never() ).save( any( MessageEntity.class ) );
    }

}
