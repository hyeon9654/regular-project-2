package external.market;

import java.util.List;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import external.market.service.ChannelService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/*
    기본 텔레그램 채널 넣기 ( 서버1 을 켤 때 한 번 )

    [1] channel 표에 아래 22곳이 한 곳도 없을 때만 22곳을 넣는다
        서버4 market-server/.env 의 TELEGRAM_TEST_CHANNELS 와 같은 목록 ( T6 원본 화면의 "텔레그램 공개 채널 · 22곳" )
        한 곳이라도 있으면 넣지 않는다 ==>> 관리 화면에서 지운 채널이 서버를 다시 켤 때 되살아나지 않는다
        ( 22곳을 모두 지우면 다음에 켤 때 다시 들어간다 , 직원이 따로 더한 채널은 상관없다 )
    [2] ApplicationRunner : 스프링이 서버를 다 켠 뒤 run() 을 한 번 불러 준다
        ( @Scheduled 처럼 우리가 부르지 않아도 스프링이 부르는 메소드 , 클래스에 implements ApplicationRunner 를 붙이고 run 을 채운다 )
    [3] 시황 표가 없는 팀원 DB 면 경고 한 줄만 남기고 넘어간다 ( 서버는 그대로 켜진다 )
*/

@Slf4j
@Component
@RequiredArgsConstructor
public class ChannelDefaults implements ApplicationRunner {

//  기본 채널 22곳 ( 공개 채널 주소 , 이 순서대로 채널 번호가 붙는다 )
    public static final List<String> HANDLES = List.of(
            "activeetf" , "bornlupin" , "globalmktinsight" , "Samsung_Global_AI_SW" ,
            "aethersemiconductor" , "cahier_de_market" , "merITz_tech" , "lim_econ" ,
            "globaletfi" , "daishinstrategy" , "Jstockclass" , "shmstory" ,
            "allbareun" , "yeonsour" , "internetgameLJH" , "defence_24" ,
            "pharmbiohana" , "eqmirae" , "hedgecat0301" , "ehdwl" ,
            "china_kis" , "HANAchina" );

    private final ChannelService channelService;


//  서버를 다 켠 뒤 스프링이 한 번 부른다
    @Override
    public void run( ApplicationArguments args ){
        try{
        //  1. 채널 표가 비어 있으면 22곳을 넣는다 ( 넣은 곳 수를 받는다 )
            int count = channelService.saveDefaults( HANDLES );

        //  2. 넣었을 때만 로그를 남긴다 ( 이미 채널이 있으면 0 )
            if( count > 0 ){ log.info( "기본 텔레그램 채널 {}곳을 넣었습니다" , count ); }
        }catch( Exception e ){
        //  3. 시황 표가 없는 DB 등 : 서버는 계속 켠다
            log.warn( "기본 텔레그램 채널을 넣지 못했습니다 {}" , e.getMessage() );
        }
    }

}
