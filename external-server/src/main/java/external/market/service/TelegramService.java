package external.market.service;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import external.market.model.dto.MessageDto;
import external.market.model.entity.ChannelEntity;
import external.market.model.entity.RunEntity;
import external.market.model.repository.ChannelRepository;
import external.market.model.repository.RunRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/*
    텔레그램 공개 채널 글 수집 ( 정적페이지 크롤링 : JSOUP , 시험 프로젝트 market-crawl 을 옮김 )

    [1] 공개 채널은 https://t.me/s/채널주소 에서 로그인 없이 최근 글 약 20개를 볼 수 있다
        더 예전 글 : https://t.me/s/채널주소?before=글번호
    [2] 글 하나의 선택자
        글 전체   : .tgme_widget_message[data-post]        data-post 속성값 = "채널주소/글번호"
        본문      : .js-message_text                        ( 답장한 원래 글은 .js-message_reply_text 라서 구분 )
        게시 시각 : .tgme_widget_message_date time          datetime 속성값 ( 세계 표준시 )
    [3] 요청 사이마다 기다린다 ( 텔레그램 서버에 부담을 주지 않으려고 , 페이지 2초 , 채널 3초 )
    [4] 읽는 채널 : channel 표에서 수집하는 채널만 ( 관리 화면 T6 에서 켜고 끈다 )
    [5] 읽는 범위 ( 12-22 거래일 6시 ~ 18시 10분마다 수집으로 바꿈 ) : 마지막으로 읽은 회차 시각 10분 전부터
        사이 회차가 실패했거나 서버가 꺼져 있었으면 그만큼 앞에서부터 읽는다 , 단 앞 거래일 같은 시각보다 앞으로는 가지 않는다
        월요일 6시 회차면 금요일 18시 회차부터라 주말 글도 들어간다 ( 겹쳐 읽은 글은 MessageService 가 거른다 )
    [6] 설정 파일에 market.telegram.enabled=true 가 있어야 수집한다
        없으면 아무 일도 안 한다 ( 시황 표가 없거나 예시 채널만 있는 팀원 컴퓨터 )
*/

@Slf4j
@Service
@RequiredArgsConstructor
public class TelegramService {

//  브라우저 정보 ( day065 CrawlingService 와 같은 값 )
    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/154.0.0.0 Safari/537.36";
    private static final String BASE_URL = "https://t.me/s/";

//  기다리는 시간 ( 밀리초 )
    private static final int PAGE_WAIT = 2000;       // 같은 채널의 다음 페이지를 읽기 전
    private static final int CHANNEL_WAIT = 3000;    // 다음 채널로 넘어가기 전
    private static final int TIMEOUT = 20000;        // 응답을 기다리는 시간 ( ECOS , KRX 와 같은 20초 )
    private static final int MAX_PAGE = 6;           // 채널 하나에서 최대 몇 페이지까지 읽을지

//  작업 이름 ( run.job , MessageService 가 이 이름으로 회차를 남긴다 ) , 마지막 회차와 겹쳐 읽는 시간 ( 분 )
    public static final String JOB = "텔레그램";
    private static final int OVERLAP = 10;

    private final ChannelRepository channelRepository;
    private final MessageService messageService;
    private final TradeDayService tradeDayService;
    private final RunRepository runRepository;

//  설정 파일의 수집 여부 ( 없으면 false ==>> 수집하지 않는다 )
    @Value ("${market.telegram.enabled:false}")
    private boolean enabled;

//  지금 수집 중인지 ( 예약 수집과 다시 실행이 겹치면 시간차를 둬도 요청이 겹치므로 하나씩만 돌린다 )
    private boolean running = false;


//  [1] 수집을 켰는지 ( ECOS , KRX 의 hasKey() 와 같은 역할 )
    public boolean isOn(){
        return enabled;
    }


//  [2] 읽기 시작 시각 ( 회차 예정 시각으로 정한다 , 다시 실행할 때도 그 회차 앞의 마지막 회차로 정한다 )
    public LocalDateTime since( LocalDateTime scheduledFor ){

    //  1. 가장 앞으로 갈 수 있는 시각 : 앞 거래일 같은 시각 ( 월요일 8시 회차면 금요일 8시 )
        LocalDateTime limit = issueSince( scheduledFor );

    //  2. 이 회차 앞에서 마지막으로 읽은 회차 ( 성공 · 자료 없음 , 실패 회차는 못 읽은 것이라 건너뛴다 )
        Optional<RunEntity> last = runRepository.findTopByJobAndStatusInAndScheduledForLessThanOrderByScheduledForDescRunIdDesc(
                JOB , List.of( "성공" , "자료 없음" ) , scheduledFor );
        if( last.isEmpty() ){ return limit; }

    //  3. 그 회차 10분 전부터 ( 그 회차가 읽는 동안 올라온 글도 놓치지 않게 겹쳐 읽는다 ) , 앞 거래일 같은 시각보다 앞이면 그 시각부터
        LocalDateTime start = last.get().getScheduledFor().minusMinutes( OVERLAP );
        if( start.isBefore( limit ) ){ return limit; }
        return start;
    }

//  [2-1] 이슈 묶기에 쓰는 글 범위의 시작 : 앞 거래일 같은 시각 ( 하루치 글 , 월요일이면 금요일부터라 주말 글도 들어간다 )
//        이슈 점수는 12시간마다 절반이 되므로 오래된 글은 순위에 거의 영향이 없다 ( IssueService , 서버3 시황 )
    public LocalDateTime issueSince( LocalDateTime scheduledFor ){
        LocalDate day = tradeDayService.previousTradeDay( scheduledFor.toLocalDate() );
        return day.atTime( scheduledFor.toLocalTime() );
    }


//  [3] 수집 시작 : 이미 수집 중이면 새로 시작하지 않는다
//  synchronized : 여러 요청이 동시에 와도 한 번에 하나씩만 들어와서 확인한다
    private synchronized boolean start(){
        if( running ){ return false; }
        running = true;
        return true;
    }

    private synchronized void end(){
        running = false;
    }

    public Map<String,Object> collect( LocalDateTime since ){

        if( start() == false ){
            Map<String,Object> result = new HashMap<>();
            result.put( "message" , "지금 수집 중이라 새로 시작하지 않았습니다." );
            return result;
        }

    //  finally : 수집이 성공해도 오류가 나도 무조건 실행 ==>> 다음 수집을 할 수 있게 풀어 준다
        try{ return crawlAll( since ); }
        finally{ end(); }
    }


//  [4] 수집하는 채널의 글을 모두 읽어서 저장
    private Map<String,Object> crawlAll( LocalDateTime since ){

    //  1. 작업 시각 , 수집하는 채널
        LocalDateTime scheduledFor = tradeDayService.scheduledMinute();
        List<ChannelEntity> channels = channelRepository.findByActiveTrueOrderByChannelIdAsc();

    //  2. 수집하는 채널이 없으면 회차도 남기지 않는다
        if( channels.size() == 0 ){
            Map<String,Object> result = new HashMap<>();
            result.put( "message" , "수집하는 채널이 없습니다." );
            return result;
        }

    //  3. 채널마다 읽기
        List<MessageDto> dtoList = new ArrayList<>();
        List<String> failList = new ArrayList<>();
        boolean failed = false;

        for( int i = 0 ; i <= channels.size()-1 ; i++ ){
            ChannelEntity channel = channels.get( i );

            try{
                List<MessageDto> list = crawlChannel( channel , since );
                dtoList.addAll( list );
                log.info( "텔레그램 {} : {}개" , channel.getHandle() , list.size() );

            }catch( HttpStatusException e ){
                failList.add( channel.getHandle() + " ( " + e.getStatusCode() + " )" );
            //  429 : 텔레그램이 "너무 자주 온다" 고 알려 준 것 ==>> 남은 채널도 멈춘다
                if( e.getStatusCode() == 429 ){
                    log.warn( "텔레그램 요청이 너무 많다는 응답 ( 429 ) , 이번 수집을 멈춤" );
                    failed = true;
                    break;
                }
            }catch( Exception e ){
            //  채널 하나가 잘못되어도 나머지 채널은 계속 읽는다
                failList.add( channel.getHandle() + " ( " + e.getClass().getSimpleName() + " )" );
            }

        //  다음 채널로 가기 전에 기다리기
            if( i < channels.size()-1 ){ sleep( CHANNEL_WAIT ); }
        }

    //  4. 한 채널도 못 읽었으면 실패 ( 인터넷이 끊겼거나 주소가 모두 틀림 )
        if( failList.size() == channels.size() ){ failed = true; }
        if( failList.size() > 0 ){ log.warn( "텔레그램 못 읽은 채널 {}" , failList ); }

    //  5. 저장 ( 회차 한 줄 + 새 글 )
        Map<String,Object> result = messageService.save( scheduledFor , failed , dtoList );
        log.info( "텔레그램 수집 {}" , result );
        return result;
    }


//  [5] 채널 하나의 글 읽기 ( 기준 시각보다 오래된 글이 나올 때까지 , 최대 6 페이지 )
    public List<MessageDto> crawlChannel( ChannelEntity channel , LocalDateTime since ) throws IOException {

        List<MessageDto> list = new ArrayList<>();
        String before = null;      // 다음 페이지 = 이 글번호보다 예전 글

        for( int page = 1 ; page <= MAX_PAGE ; page++ ){

        //  1. 크롤링 페이지 지정
            String url = BASE_URL + channel.getHandle();
            if( before != null ){ url += "?before=" + before; }

        //  2. JSOUP 으로 가져오기
            Document document = fetch( url );

        //  3. 글 전체 추출 ( 페이지 안에서는 오래된 글이 위 , 최신 글이 아래 )
            Elements posts = document.select( ".tgme_widget_message[data-post]" );
            if( posts.size() == 0 ){ break; }

            boolean old = false;   // 기준 시각보다 오래된 글이 나왔는지
            for( Element post : posts ){

                Element time = post.selectFirst( ".tgme_widget_message_date time" );
                if( time == null ){ continue; }
                LocalDateTime postedAt = koreaTime( time.attr( "datetime" ) );
                if( postedAt.isBefore( since ) ){ old = true; continue; }

            //  4. 본문이 없는 글 ( 사진만 있는 글 ) 은 건너뛰기
            //  wholeText() : 줄바꿈을 살려서 글자만 추출 , text() 는 한 줄로 이어 붙임
                Element body = post.selectFirst( ".js-message_text" );
                if( body == null || body.wholeText().isBlank() ){ continue; }

            //  5. message ( 원문 ) 표 모양으로 담기
                list.add( MessageDto.builder()
                        .channelId( channel.getChannelId() )
                        .sourceKey( post.attr( "data-post" ) )
                        .body( body.wholeText().strip() )
                        .postedAt( postedAt )
                        .build() );
            }

        //  6. 오래된 글까지 봤으면 끝 , 아니면 이 페이지의 첫 글보다 예전 페이지로
            if( old ){ break; }
            before = postId( posts.get( 0 ) );
            sleep( PAGE_WAIT );
        }

        return list;
    }


//  [6] 작은 도구들

//  인터넷에서 페이지 가져오기
//  protected : 시험에서 이 메소드만 바꿔 끼워 , 인터넷 없이 정해 둔 페이지를 돌려준다
    protected Document fetch( String url ) throws IOException {
        return Jsoup.connect( url ).userAgent( USER_AGENT ).timeout( TIMEOUT ).get();
    }

//  기다리기 ( 밀리초 , 시험에서는 바꿔 끼워 기다리지 않는다 )
    protected void sleep( int millis ){
        try{ Thread.sleep( millis ); }
        catch( InterruptedException e ){ Thread.currentThread().interrupt(); }
    }

//  "채널주소/글번호" 에서 글번호만
    private String postId( Element post ){
        String[] part = post.attr( "data-post" ).split( "/" );
        return part[ part.length - 1 ];
    }

//  세계 표준시 "2026-12-03T06:25:11+00:00" ==>> 한국 시간
    private LocalDateTime koreaTime( String datetime ){
        return OffsetDateTime.parse( datetime ).atZoneSameInstant( TradeDayService.SEOUL ).toLocalDateTime();
    }

}
