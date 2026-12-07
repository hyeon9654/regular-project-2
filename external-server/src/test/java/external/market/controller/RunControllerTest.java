package external.market.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import external.market.model.entity.RunEntity;
import external.market.model.repository.RunRepository;
import external.market.service.RunService;

/*
    작업 회차 API 시험 ( DB 대신 mock 저장소 )
    MockMvc : 서버를 켜지 않고 컨트롤러 주소에 가짜 요청을 보내 , 돌아온 JSON 을 확인한다
*/

class RunControllerTest {

    private final RunRepository runRepository = mock( RunRepository.class );
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup( new RunController( new RunService( runRepository ) ) ).build();

//  DB 에 있는 회차 한 줄 ( 기록 일시는 BaseTime 이 채우는 값이라 시험에서는 직접 넣는다 )
    private RunEntity run( Long runId , String job , LocalDateTime scheduledFor , String status , LocalDateTime createdAt ){
        RunEntity run = RunEntity.builder().runId( runId ).job( job ).scheduledFor( scheduledFor ).status( status ).build();
        ReflectionTestUtils.setField( run , "createdAt" , createdAt );
        return run;
    }

    @Test
    @DisplayName ("최근 회차를 DB 가 준 순서 ( 번호 큰 것부터 ) 그대로 돌려준다")
    void findRecent() throws Exception {
        when( runRepository.findTop10ByOrderByRunIdDesc() ).thenReturn( List.of(
                run( 2L , "ECOS" , LocalDateTime.of( 2026 , 12 , 7 , 8 , 0 ) , "자료 없음" , LocalDateTime.of( 2026 , 12 , 7 , 8 , 0 , 8 ) ) ,
                run( 1L , "KRX" , LocalDateTime.of( 2026 , 12 , 4 , 8 , 0 ) , "성공" , LocalDateTime.of( 2026 , 12 , 4 , 8 , 0 , 10 ) ) ) );

        mockMvc.perform( get( "/api/staff/market/runs" ) )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.length()" ).value( 2 ) )
                .andExpect( jsonPath( "$[0].runId" ).value( 2 ) )
                .andExpect( jsonPath( "$[0].job" ).value( "ECOS" ) )
                .andExpect( jsonPath( "$[0].scheduledFor" ).value( "2026-12-07T08:00:00" ) )
                .andExpect( jsonPath( "$[0].status" ).value( "자료 없음" ) )
                .andExpect( jsonPath( "$[0].createdAt" ).value( "2026-12-07T08:00:08" ) )
                .andExpect( jsonPath( "$[1].runId" ).value( 1 ) )
                .andExpect( jsonPath( "$[1].job" ).value( "KRX" ) );
    }

}
