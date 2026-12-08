package external.market.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;

import external.market.model.dto.RunDto;
import external.market.model.entity.RunEntity;
import external.market.model.repository.RunRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/*
    작업 회차 ( 관리 화면 T6 작업 기록 )

    [1] 최근 회차 10개 조회
    [2] 다시 실행 : 자료 없음 회차의 작업을 지금 한 번 더 돌린다 ( 새 회차 한 줄이 생긴다 )
        서버1 에서 돌리는 ECOS , KRX , 텔레그램만 된다 ( 이슈 묶기 , AI 작업은 아직 서버1 에 없다 )

    바깥 API 를 부르는 동안 DB 연결을 붙잡지 않도록 이 클래스에는 @Transactional 을 걸지 않는다
    ( 저장은 IndicatorService.save , MessageService.save 가 자기 @Transactional 로 한다 )
*/

@Slf4j
@Service
@RequiredArgsConstructor
public class RunService {

    private final RunRepository runRepository;
    private final EcosService ecosService;
    private final KrxService krxService;
    private final TradeDayService tradeDayService;
    private final TelegramService telegramService;


//  [1] 최근 회차 10개
    public List<RunDto> findRecent(){

    //  1. DB 에서 최근 10줄
        List<RunEntity> runEntities = runRepository.findTop10ByOrderByRunIdDesc();

    //  2. 엔티티 ==>> DTO
        List<RunDto> runDtos = runEntities.stream().map( ( entity ) -> { return RunDto.from( entity ); } ).toList();

        return runDtos;
    }


//  [2] 다시 실행 ( 다시 돌렸으면 true , 다시 돌릴 수 없는 회차면 false )
    public boolean retry( Long runId ){

    //  1. 회차 찾기
        if( runId == null ){ return false; }
        Optional<RunEntity> optional = runRepository.findById( runId );
        if( optional.isPresent() == false ){ return false; }
        RunEntity runEntity = optional.get();

    //  2. 자료 없음 회차만 ( 화면도 자료 없음 줄에만 다시 실행 버튼이 있다 )
        if( runEntity.getStatus().equals( "자료 없음" ) == false ){ return false; }

    //  3. 작업마다 다시 돌리기 ( 인증키가 없거나 텔레그램 수집을 안 켰으면 못 한다 )
        try{
            if( runEntity.getJob().equals( "ECOS" ) && ecosService.hasKey() ){
            //  ECOS 는 늘 오늘부터 7일 전까지 받아서 , 그 회차가 못 받은 날도 들어 있다
                ecosService.collect();
                return true;
            }
            if( runEntity.getJob().equals( "KRX" ) && krxService.hasKey() ){
            //  KRX 는 그 회차가 받으려던 날 ( 그 회차 날짜의 앞 거래일 ) 을 다시 받는다
                LocalDate tradeDate = tradeDayService.previousTradeDay( runEntity.getScheduledFor().toLocalDate() );
                krxService.collect( tradeDate );
                return true;
            }
            if( runEntity.getJob().equals( "텔레그램" ) && telegramService.isOn() ){
            //  텔레그램은 그 회차와 같은 범위를 다시 읽는다 ( 아침 회차면 앞 거래일 7시부터 )
                Map<String,Object> result = telegramService.collect( telegramService.since( runEntity.getScheduledFor() ) );
            //  지금 수집 중이거나 수집하는 채널이 없으면 결과에 status 가 없다 ==>> false
                return result.containsKey( "status" );
            }
        }catch( Exception e ){
        //  저장하다 오류 ( 8시 수집과 겹쳐 같은 값을 두 번 넣으려 한 경우 등 )
            log.warn( "다시 실행 실패 {}" , e.getMessage() );
        }
        return false;
    }

}
