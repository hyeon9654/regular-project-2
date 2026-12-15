package external.market.service;

import java.time.LocalDateTime;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import external.ai.AiJobs;
import external.market.model.dto.JobDto;

import io.lettuce.core.RedisException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/*
    서버3 시황 에 작업 부탁하기 ( 이슈 묶기 , AI 피드백 , 12-14 HTTP 에서 서버3 담당자 작업 큐로 옮김 )

    [1] 작업 큐는 서버3 담당자 코드 ( external.ai.AiJobs , ai-server/job_worker.py ) 를 그대로 쓴다
        부탁 : Redis Hash ai:jobs:종류:job:active 에 상태 QUEUED 와 보내는 값을 쓰고 , List ai:jobs:종류:ready 에 번호를 넣는다
        서버3 일꾼이 꺼내 일하고 결과를 같은 Hash 에 쓴다 ==>> MarketJobResults 가 1초마다 읽어 DB 에 저장한다
    [2] 작업 번호는 늘 active 하나 ==>> 한 번에 한 회차만 ( 앞 회차가 아직 안 끝났으면 부탁이 거절된다 )
    [3] run 번호를 부탁할 때 미리 받아 두고 , 결과를 저장할 때 그 번호로 run 한 줄을 넣는다 ( 같은 결과를 두 번 받아도 한 줄만 )
    JdbcTemplate : SQL 을 직접 적어 실행하는 스프링 도구 ( JPA 저장소로는 시퀀스 다음 번호 받기 , 번호를 정해 넣기를 할 수 없어서 쓴다 )
*/

@Slf4j
@Service
@RequiredArgsConstructor
public class MarketJobService {

//  작업 번호 ( 종류마다 하나 )
    public static final String ACTIVE = "active";

    private final AiJobs jobs;
    private final JdbcTemplate jdbc;


//  [1] 시황 Redis 설정이 있는지 ( 없으면 이슈 묶기 , AI 피드백 예약이 쉰다 )
    public boolean enabled(){
        return jobs.enabled();
    }


//  [2] 작업 부탁 ( 부탁했으면 true , 설정이 없거나 앞 회차가 아직 안 끝났거나 Redis 가 꺼져 있으면 false )
//      kind : 작업 종류 ( 이슈 묶기 market , AI 피드백 market-feedback )
    public boolean submit( String kind , LocalDateTime scheduledFor ){

    //  1. 시황 Redis 설정이 없으면 못 한다
        if( enabled() == false ){ return false; }

    //  2. run 번호 미리 받기 ( select nextval( ... ) : run 표 번호 시퀀스의 다음 번호 , 거절되면 그 번호는 건너뛴다 )
        Long runId = jdbc.queryForObject( "select nextval( pg_get_serial_sequence( 'market.run' , 'run_id' ) )" , Long.class );

    //  3. 부탁 ( submit 결과 1 : 넣음 , 0 : 같은 부탁이 이미 있음 , -1 : 다른 부탁이 아직 안 끝남 )
        JobDto jobDto = JobDto.builder()
                .runId( runId )
                .scheduledFor( scheduledFor )
                .submittedAt( LocalDateTime.now( TradeDayService.SEOUL ) )
                .build();
        try{
            return jobs.submit( kind , ACTIVE , jobDto ) == 1;
        }catch( RedisException e ){
            log.warn( "시황 작업 부탁 실패 {} {}" , kind , e.getClass().getSimpleName() );
            return false;
        }
    }


//  [3] 미리 받아 둔 번호로 run 한 줄 넣기 ( 넣었으면 true , 이미 있으면 false )
//      overriding system value : 자동으로 붙는 번호 칸에 번호를 직접 넣겠다는 뜻
//      on conflict ( run_id ) do nothing : 같은 번호가 이미 있으면 아무것도 하지 않는다 ( 같은 결과를 두 번 저장하지 않게 )
//      생성 시각은 BaseTime ( @CreatedDate ) 처럼 서버1 시계로 채운다
    public boolean insertRun( Long runId , String job , LocalDateTime scheduledFor , String status ){
        int inserted = jdbc.update(
                "insert into market.run ( run_id , job , scheduled_for , status , created_at ) "
                + "overriding system value values ( ? , ? , ? , ? , ? ) on conflict ( run_id ) do nothing" ,
                runId , job , scheduledFor , status , LocalDateTime.now() );
        return inserted == 1;
    }

}
