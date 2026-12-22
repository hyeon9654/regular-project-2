package external.market.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import external.market.model.dto.MessageDto;
import external.market.model.entity.ChannelEntity;
import external.market.model.entity.RunEntity;
import external.market.model.repository.ChannelRepository;
import external.market.model.repository.RunRepository;

/*
    텔레그램 수집 시험 ( 인터넷 , DB 없이 )

    fetch ( 페이지 가져오기 ) 와 sleep ( 기다리기 ) 만 바꿔 끼운 TelegramService 로 시험한다
    pages 에 넣어 둔 주소는 그 페이지를 , errors 에 넣어 둔 주소는 그 오류 번호를 돌려준다
*/

class TelegramServiceTest {

//  읽기 시작 시각 : 12월 7일 ( 월 ) 아침 7시 ( 한국 ) = 12월 6일 22시 ( 세계 표준시 )
    private static final LocalDateTime SINCE = LocalDateTime.of( 2026 , 12 , 7 , 7 , 0 );
    private static final LocalDateTime NOW = LocalDateTime.of( 2026 , 12 , 8 , 7 , 0 );

//  텔레그램 페이지의 게시 시각 ( 세계 표준시 )
    private static final String OLD = "2026-12-06T21:00:00+00:00";      // 한국 12월 7일 6시 ( 읽기 시작 전 )
    private static final String NEW = "2026-12-07T01:00:00+00:00";      // 한국 12월 7일 10시

    private final ChannelRepository channelRepository = mock( ChannelRepository.class );
    private final MessageService messageService = mock( MessageService.class );
    private final TradeDayService tradeDayService = mock( TradeDayService.class );
    private final RunRepository runRepository = mock( RunRepository.class );

    private final Map<String,Document> pages = new HashMap<>();             // 주소 ==>> 페이지
    private final Map<String,Integer> errors = new HashMap<>();             // 주소 ==>> 오류 번호
    private final List<String> fetched = new ArrayList<>();                 // 가져간 주소 ( 순서대로 )
    private final List<Map<String,Object>> inside = new ArrayList<>();      // 수집 도중에 또 부른 결과

//  fetch , sleep 만 바꿔 끼운 서비스 ( 이름 없는 자식 클래스로 부모 메소드를 덮어쓴다 )
    private final TelegramService telegramService = new TelegramService( channelRepository , messageService , tradeDayService , runRepository ){

        @Override
        protected Document fetch( String url ) throws IOException {
            fetched.add( url );
        //  busy 채널은 수집하는 도중에 한 번 더 부른다 ( 다시 실행이 겹친 것처럼 )
            if( url.equals( "https://t.me/s/busy" ) ){ inside.add( collect( SINCE ) ); }
            if( errors.containsKey( url ) ){ throw new HttpStatusException( "시험 오류" , errors.get( url ) , url ); }
            return pages.get( url );
        }

        @Override
        protected void sleep( int millis ){ }
    };

//  글 하나 ( 텔레그램 페이지와 같은 class 이름 ) , text 가 null 이면 사진만 있는 글
    private String post( String key , String utc , String text ){
        String body = "";
        if( text != null ){ body = "<div class=\"tgme_widget_message_text js-message_text\">" + text + "</div>"; }
        return "<div class=\"tgme_widget_message js-widget_message\" data-post=\"" + key + "\">"
                + body
                + "<a class=\"tgme_widget_message_date\"><time datetime=\"" + utc + "\">시각</time></a>"
                + "</div>";
    }

//  답장 글 ( 인용한 원래 글은 js-message_reply_text , 답장 본문은 js-message_text )
    private String reply( String key , String utc , String quote , String text ){
        return "<div class=\"tgme_widget_message js-widget_message\" data-post=\"" + key + "\">"
                + "<a class=\"tgme_widget_message_reply\"><div class=\"tgme_widget_message_text js-message_reply_text\">" + quote + "</div></a>"
                + "<div class=\"tgme_widget_message_text js-message_text\">" + text + "</div>"
                + "<a class=\"tgme_widget_message_date\"><time datetime=\"" + utc + "\">시각</time></a>"
                + "</div>";
    }

//  페이지 하나
    private Document page( String posts ){
        return Jsoup.parse( "<html><body><section>" + posts + "</section></body></html>" );
    }

//  수집하는 채널 하나
    private ChannelEntity channel( Long channelId , String handle ){
        return ChannelEntity.builder().channelId( channelId ).handle( handle ).active( true ).build();
    }

    @Test
    @DisplayName ("채널 하나 : 오래된 글이 나올 때까지 앞 페이지로 가며 , 사진만 있는 글은 빼고 , 답장은 본문만 담는다")
    void crawlChannel() throws Exception {
    //  1쪽 ( 최근 ) : 글 11 , 12 ( 사진만 ) , 13 ( 답장 ) ==>> 오래된 글이 없으니 글 11 앞쪽을 더 읽는다
        pages.put( "https://t.me/s/alpha" , page(
                post( "alpha/11" , "2026-12-07T23:30:00+00:00" , "첫 줄<br>둘째 줄" )
              + post( "alpha/12" , "2026-12-07T23:40:00+00:00" , null )
              + reply( "alpha/13" , "2026-12-07T23:50:00+00:00" , "인용한 원래 글" , "답장 본문" ) ) );
    //  2쪽 : 글 9 는 읽기 시작 ( 한국 7시 ) 1분 전 ==>> 여기서 멈춘다 , 글 10 은 딱 7시라 담는다
        pages.put( "https://t.me/s/alpha?before=11" , page(
                post( "alpha/9" , "2026-12-06T21:59:00+00:00" , "오래된 글" )
              + post( "alpha/10" , "2026-12-06T22:00:00+00:00" , "7시 글" ) ) );

        List<MessageDto> list = telegramService.crawlChannel( channel( 1L , "alpha" ) , SINCE );

        assertEquals( List.of( "https://t.me/s/alpha" , "https://t.me/s/alpha?before=11" ) , fetched );
        assertEquals( 3 , list.size() );

    //  글 11 : 줄바꿈 ( br ) 을 살리고 , 세계 표준시 23시 30분 ==>> 한국 다음 날 8시 30분
        assertEquals( "alpha/11" , list.get( 0 ).getSourceKey() );
        assertEquals( "첫 줄\n둘째 줄" , list.get( 0 ).getBody() );
        assertEquals( LocalDateTime.of( 2026 , 12 , 8 , 8 , 30 ) , list.get( 0 ).getPostedAt() );
        assertEquals( 1L , list.get( 0 ).getChannelId() );

    //  글 13 : 인용한 원래 글은 빼고 답장 본문만
        assertEquals( "alpha/13" , list.get( 1 ).getSourceKey() );
        assertEquals( "답장 본문" , list.get( 1 ).getBody() );

    //  글 10 : 읽기 시작 시각과 같은 글
        assertEquals( "alpha/10" , list.get( 2 ).getSourceKey() );
        assertEquals( SINCE , list.get( 2 ).getPostedAt() );
    }

    @Test
    @DisplayName ("채널 하나를 못 읽어도 나머지는 읽고 , 읽은 글을 회차와 함께 저장한다")
    void collect(){
        when( tradeDayService.scheduledMinute() ).thenReturn( NOW );
        when( channelRepository.findByActiveTrueOrderByChannelIdAsc() ).thenReturn( List.of(
                channel( 1L , "alpha" ) , channel( 2L , "beta" ) , channel( 3L , "gamma" ) ) );
        pages.put( "https://t.me/s/alpha" , page( post( "alpha/9" , OLD , "오래된 글" ) + post( "alpha/10" , NEW , "알파 글" ) ) );
        errors.put( "https://t.me/s/beta" , 404 );
        pages.put( "https://t.me/s/gamma" , page( post( "gamma/5" , OLD , "오래된 글" ) + post( "gamma/6" , NEW , "감마 글" ) ) );
        when( messageService.save( any() , anyBoolean() , any() ) ).thenReturn( Map.of( "job" , "텔레그램" , "status" , "성공" ) );

        Map<String,Object> result = telegramService.collect( SINCE );

        assertEquals( "성공" , result.get( "status" ) );
        ArgumentCaptor<List<MessageDto>> captor = ArgumentCaptor.forClass( List.class );
        verify( messageService ).save( eq( NOW ) , eq( false ) , captor.capture() );
        assertEquals( 2 , captor.getValue().size() );
        assertEquals( "alpha/10" , captor.getValue().get( 0 ).getSourceKey() );
        assertEquals( "gamma/6" , captor.getValue().get( 1 ).getSourceKey() );
        assertEquals( 3L , captor.getValue().get( 1 ).getChannelId() );
    }

    @Test
    @DisplayName ("텔레그램이 그만 오라고 하면 ( 429 ) 남은 채널은 읽지 않고 , 읽은 것까지 실패로 저장한다")
    void tooMany(){
        when( tradeDayService.scheduledMinute() ).thenReturn( NOW );
        when( channelRepository.findByActiveTrueOrderByChannelIdAsc() ).thenReturn( List.of(
                channel( 1L , "alpha" ) , channel( 2L , "beta" ) , channel( 3L , "gamma" ) ) );
        pages.put( "https://t.me/s/alpha" , page( post( "alpha/9" , OLD , "오래된 글" ) + post( "alpha/10" , NEW , "알파 글" ) ) );
        errors.put( "https://t.me/s/beta" , 429 );

        telegramService.collect( SINCE );

        assertFalse( fetched.contains( "https://t.me/s/gamma" ) );
        ArgumentCaptor<List<MessageDto>> captor = ArgumentCaptor.forClass( List.class );
        verify( messageService ).save( eq( NOW ) , eq( true ) , captor.capture() );
        assertEquals( 1 , captor.getValue().size() );
    }

    @Test
    @DisplayName ("한 채널도 못 읽으면 실패로 저장한다")
    void allFailed(){
        when( tradeDayService.scheduledMinute() ).thenReturn( NOW );
        when( channelRepository.findByActiveTrueOrderByChannelIdAsc() ).thenReturn( List.of( channel( 1L , "alpha" ) , channel( 2L , "beta" ) ) );
        errors.put( "https://t.me/s/alpha" , 404 );
        errors.put( "https://t.me/s/beta" , 500 );

        telegramService.collect( SINCE );

        verify( messageService ).save( eq( NOW ) , eq( true ) , eq( List.of() ) );
    }

    @Test
    @DisplayName ("수집하는 채널이 없으면 텔레그램도 , DB 회차도 건드리지 않는다")
    void noChannel(){
        when( channelRepository.findByActiveTrueOrderByChannelIdAsc() ).thenReturn( List.of() );

        Map<String,Object> result = telegramService.collect( SINCE );

        assertFalse( result.containsKey( "status" ) );
        assertEquals( 0 , fetched.size() );
        verify( messageService , never() ).save( any() , anyBoolean() , any() );
    }

    @Test
    @DisplayName ("수집하는 도중에 또 부르면 새로 시작하지 않고 , 끝난 뒤에는 다시 수집한다")
    void busy(){
        when( tradeDayService.scheduledMinute() ).thenReturn( NOW );
        when( channelRepository.findByActiveTrueOrderByChannelIdAsc() ).thenReturn( List.of( channel( 1L , "busy" ) ) );
        pages.put( "https://t.me/s/busy" , page( post( "busy/1" , OLD , "오래된 글" ) ) );

    //  1. 수집 도중에 부른 collect 는 status 없이 "지금 수집 중" 만 돌려준다
        telegramService.collect( SINCE );
        assertEquals( 1 , inside.size() );
        assertFalse( inside.get( 0 ).containsKey( "status" ) );

    //  2. 끝난 뒤에는 다시 수집한다 ( finally 로 풀어 줬다 )
        telegramService.collect( SINCE );
        verify( messageService , times( 2 ) ).save( any() , anyBoolean() , any() );
    }

//  마지막으로 읽은 회차를 이 시각으로 정해 두기 ( null 이면 회차가 하나도 없음 )
    private void lastRound( LocalDateTime scheduledFor , LocalDateTime last ){
        Optional<RunEntity> run = Optional.empty();
        if( last != null ){ run = Optional.of( RunEntity.builder().job( "텔레그램" ).scheduledFor( last ).status( "성공" ).build() ); }
        when( runRepository.findTopByJobAndStatusInAndScheduledForLessThanOrderByScheduledForDescRunIdDesc( "텔레그램" , List.of( "성공" , "자료 없음" ) , scheduledFor ) ).thenReturn( run );
    }

    @Test
    @DisplayName ("읽는 범위 : 마지막으로 읽은 회차 10분 전부터 , 앞 거래일 같은 시각보다 앞으로는 가지 않는다")
    void since(){
    //  12월 7일 ( 월 ) 의 앞 거래일은 12월 4일 ( 금 )
        when( tradeDayService.previousTradeDay( LocalDate.of( 2026 , 12 , 7 ) ) ).thenReturn( LocalDate.of( 2026 , 12 , 4 ) );
        LocalDateTime monday810 = LocalDateTime.of( 2026 , 12 , 7 , 8 , 10 );
        LocalDateTime monday6 = LocalDateTime.of( 2026 , 12 , 7 , 6 , 0 );

    //  1. 앞 회차 8시가 성공 ==>> 7시 50분부터
        lastRound( monday810 , LocalDateTime.of( 2026 , 12 , 7 , 8 , 0 ) );
        assertEquals( LocalDateTime.of( 2026 , 12 , 7 , 7 , 50 ) , telegramService.since( monday810 ) );

    //  2. 월요일 6시 : 마지막 회차가 금요일 18시 ==>> 금요일 17시 50분부터 ( 주말 글도 읽는다 )
        lastRound( monday6 , LocalDateTime.of( 2026 , 12 , 4 , 18 , 0 ) );
        assertEquals( LocalDateTime.of( 2026 , 12 , 4 , 17 , 50 ) , telegramService.since( monday6 ) );

    //  3. 오래 못 읽었으면 앞 거래일 같은 시각까지만 ( 금요일 8시 10분 )
        lastRound( monday810 , LocalDateTime.of( 2026 , 12 , 3 , 12 , 0 ) );
        assertEquals( LocalDateTime.of( 2026 , 12 , 4 , 8 , 10 ) , telegramService.since( monday810 ) );

    //  4. 회차가 하나도 없으면 앞 거래일 같은 시각부터
        lastRound( monday810 , null );
        assertEquals( LocalDateTime.of( 2026 , 12 , 4 , 8 , 10 ) , telegramService.since( monday810 ) );
    }

    @Test
    @DisplayName ("이슈 묶기 글 범위 : 앞 거래일 같은 시각부터 ( 하루치 , 월요일이면 금요일부터 )")
    void issueSince(){
        when( tradeDayService.previousTradeDay( LocalDate.of( 2026 , 12 , 7 ) ) ).thenReturn( LocalDate.of( 2026 , 12 , 4 ) );
        assertEquals( LocalDateTime.of( 2026 , 12 , 4 , 6 , 5 ) , telegramService.issueSince( LocalDateTime.of( 2026 , 12 , 7 , 6 , 5 ) ) );
        assertEquals( LocalDateTime.of( 2026 , 12 , 4 , 16 , 5 ) , telegramService.issueSince( LocalDateTime.of( 2026 , 12 , 7 , 16 , 5 ) ) );
    }

}
