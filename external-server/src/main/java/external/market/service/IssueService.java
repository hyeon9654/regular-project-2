package external.market.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import external.market.InternalToken;
import external.market.model.dto.IssueDto;
import external.market.model.dto.IssueRunDto;
import external.market.model.dto.MessageDto;
import external.market.model.dto.RunDto;
import external.market.model.entity.CitationEntity;
import external.market.model.entity.CitationId;
import external.market.model.entity.IssueEntity;
import external.market.model.entity.MessageEntity;
import external.market.model.entity.RunEntity;
import external.market.model.repository.CitationRepository;
import external.market.model.repository.IssueRepository;
import external.market.model.repository.MessageRepository;
import external.market.model.repository.RunRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/*
    이슈 묶기 ( 서버3 시황 , ai-server 의 market 과 주고받기 , 12-10 서버4 를 서버3 에 합침 )

    [1] 서버3 연결 설정이 있는지 ( 서버3 주소와 토큰 , 없는 팀원 컴퓨터에서는 07:05 · 11:55 · 16:05 예약이 쉰다 )
    [2] 묶을 글 주기 : 그 회차 범위에 올라온 텔레그램 글
        범위 규칙은 텔레그램 수집과 같다 ( 아침 회차면 앞 거래일 7시부터 , 점심 · 오후 회차면 그날 7시부터 ) ==>> 거래일 계산은 서버1 에만 있다
    [3] 결과 저장 : 서버3 이 보낸 결과를 run 1줄 , issue , citation 으로 한 번에 저장한다
    [4] 묶기 시작 부탁 : 서버3 POST /market/jobs/issues ( 07:05 · 11:55 · 16:05 예약 , T6 다시 실행 )
        서버3 은 바로 true 를 돌려주고 뒤에서 묶는다 ( 약 3분 , 끝나면 [3] 을 부른다 )
        서버3 이 꺼져 있거나 토큰이 틀려서 부탁하지 못하면 이 회차를 실패로 남긴다 ( T6 작업 기록에 보인다 )
    [5] T2 이슈 Top 20 조회 : 한 회차의 이슈를 순위 순서로 , 이슈마다 묶은 글을 최근 글부터 ( 맨 앞이 대표 글 )
        회차를 고르지 않으면 가장 최근에 성공한 회차 , 같은 날 회차들과 묶을 범위의 글 수 · 채널 수도 함께 준다
*/

@Slf4j
@Service
@RequiredArgsConstructor
public class IssueService {

//  작업 이름 ( run.job )
    public static final String JOB = "이슈 묶기";

//  서버3 이 보낼 수 있는 결과
    private static final List<String> STATUSES = List.of( "성공" , "자료 없음" , "실패" );

    private final RunRepository runRepository;
    private final IssueRepository issueRepository;
    private final CitationRepository citationRepository;
    private final MessageRepository messageRepository;
    private final TelegramService telegramService;
    private final RestClient marketClient;              // MarketConfig 의 marketClient ( 서버3 은 바로 답하므로 20초면 넉넉하다 )

//  서버3 주소 ( 예 : http://127.0.0.1:8000 ) , 서버3 에 보낼 토큰 ( 서버3 market/.env 의 MARKET_INBOUND_TOKEN 과 같은 값 )
//  설정 이름 market.server4.* 와 이 필드 이름은 팀원 설정 파일이 그대로 쓰도록 예전 이름을 둔다
    @Value ("${market.server4.url:}")
    private String server4Url;

    @Value ("${market.server4.token:}")
    private String server4Token;


//  [1] 서버3 연결 설정이 있는지
    public boolean hasServer4(){
        boolean hasUrl = server4Url != null && server4Url.isBlank() == false;
        boolean hasToken = server4Token != null && server4Token.isBlank() == false;
        return hasUrl && hasToken;
    }


//  [2] 묶을 글 ( 서버3 이 부른다 , 올라온 순서대로 )
    public List<MessageDto> findMessages( LocalDateTime scheduledFor ){

    //  1. 범위 : 텔레그램 수집과 같은 시작 시각부터 회차 시각 앞까지
        LocalDateTime start = telegramService.since( scheduledFor );

    //  2. DB 에서 꺼내기
        List<MessageEntity> messageEntities = messageRepository.findByPostedAtGreaterThanEqualAndPostedAtLessThanOrderByPostedAtAsc( start , scheduledFor );

    //  3. 엔티티 ==>> DTO
        List<MessageDto> messageDtos = new ArrayList<>();
        for( MessageEntity messageEntity : messageEntities ){
            messageDtos.add( MessageDto.from( messageEntity ) );
        }
        return messageDtos;
    }


//  [3] 결과 저장 ( 저장했으면 true , 결과 모양이 틀리면 false )
//  @Transactional : 회차 , 이슈 , 원문 연결이 모두 들어가거나 , 하나라도 실패하면 모두 되돌린다
    @Transactional
    public boolean save( IssueRunDto issueRunDto ){

    //  1. 회차 시각과 결과가 있어야 한다
        if( issueRunDto == null || issueRunDto.getScheduledFor() == null ){ return false; }
        if( STATUSES.contains( issueRunDto.getStatus() ) == false ){ return false; }
        List<IssueDto> issueDtos = issueRunDto.getIssues();
        if( issueDtos == null ){ issueDtos = new ArrayList<>(); }

    //  2. 성공이면 이슈가 있어야 하고 , 자료 없음 · 실패면 이슈가 없어야 한다
        boolean success = issueRunDto.getStatus().equals( "성공" );
        boolean hasIssue = issueDtos.size() > 0;
        if( success != hasIssue ){ return false; }

    //  3. 이슈마다 순위 , 제목 , 점수 , 묶은 글이 있어야 한다
        Set<Long> messageIds = new HashSet<>();
        for( IssueDto issueDto : issueDtos ){
            if( issueDto.getRanking() == null || issueDto.getScore() == null ){ return false; }
            if( issueDto.getTitle() == null || issueDto.getTitle().isBlank() ){ return false; }
            if( issueDto.getMessageIds() == null || issueDto.getMessageIds().isEmpty() ){ return false; }
            messageIds.addAll( issueDto.getMessageIds() );
        }

    //  4. 묶은 글이 모두 DB 에 있어야 한다 ( 없는 글 번호면 citation 외래 키 오류 )
    //     select ... where message_id in ( ... ) 로 찾은 수 = 보낸 글 번호 수
        if( messageRepository.findAllById( messageIds ).size() != messageIds.size() ){ return false; }

    //  5. 회차 한 줄 저장 ( 저장하면 run_id 가 정해진다 )
        RunEntity runEntity = runRepository.save( RunEntity.builder()
                .job( JOB )
                .scheduledFor( issueRunDto.getScheduledFor() )
                .status( issueRunDto.getStatus() )
                .build() );

    //  6. 이슈 저장 , 이슈마다 묶은 글과 잇기 ( 같은 글 번호가 두 번 와도 한 줄만 )
        for( IssueDto issueDto : issueDtos ){
            IssueEntity issueEntity = issueRepository.save( issueDto.toEntity( runEntity.getRunId() ) );
            for( Long messageId : new LinkedHashSet<>( issueDto.getMessageIds() ) ){
                citationRepository.save( CitationEntity.builder()
                        .issueId( issueEntity.getIssueId() )
                        .messageId( messageId )
                        .build() );
            }
        }
        return true;
    }


//  [4] 서버3 에 묶기 시작 부탁 ( 시작했으면 true , 연결 설정이 없거나 이미 묶는 중이거나 부탁을 못 했으면 false )
    public boolean start( LocalDateTime scheduledFor ){

    //  1. 서버3 연결 설정이 없으면 못 한다
        if( hasServer4() == false ){ return false; }

    //  2. 부탁하기 ( 보내는 값 { scheduledFor } , 서버3 답 true : 시작함 , false : 이미 묶는 중 )
        try{
            Boolean started = marketClient.post()
                    .uri( server4Url + "/market/jobs/issues" )
                    .header( InternalToken.HEADER , server4Token )
                    .contentType( MediaType.APPLICATION_JSON )
                    .body( Map.of( "scheduledFor" , scheduledFor ) )
                    .retrieve()
                    .body( Boolean.class );
            return Boolean.TRUE.equals( started );
        }catch( RestClientException e ){
        //  3. 서버3 이 꺼져 있거나 토큰이 틀림 ==>> 이 회차를 실패로 남긴다 ( 토큰이 오류 내용에 섞이지 않게 종류만 로그 )
            log.warn( "서버3 이슈 묶기 부탁 실패 {}" , e.getClass().getSimpleName() );
            runRepository.save( RunEntity.builder()
                    .job( JOB )
                    .scheduledFor( scheduledFor )
                    .status( "실패" )
                    .build() );
            return false;
        }
    }


//  [5] T2 이슈 Top 20 ( runId 가 없으면 가장 최근에 성공한 회차 )
//      이슈 묶기 회차가 아니거나 없는 번호 , 성공한 회차가 아직 없으면 빈 결과 ( runId 는 null , 목록은 비어 있음 )
    public IssueRunDto findRound( Long runId ){

    //  1. 회차 고르기
        Optional<RunEntity> optional;
        if( runId == null ){
            optional = runRepository.findTopByJobAndStatusOrderByScheduledForDescRunIdDesc( JOB , "성공" );
        }else{
            optional = runRepository.findById( runId );
        }
        if( optional.isEmpty() || optional.get().getJob().equals( JOB ) == false ){
            return IssueRunDto.builder().rounds( new ArrayList<>() ).issues( new ArrayList<>() ).build();
        }
        RunEntity runEntity = optional.get();

    //  2. 이슈 ( 순위 순서 ) 와 이슈마다 묶은 글
        List<IssueDto> issueDtos = findIssues( runEntity.getRunId() );

    //  3. 같은 날 회차들 ( 예정 시각 순서로 꺼내고 , 같은 시각이 여러 줄이면 처음 나온 줄 = 가장 최근 결과만 )
    //     같은 시각이 여러 줄인 경우 : 자료 없음 회차를 T6 에서 다시 실행하면 같은 예정 시각으로 새 줄이 생긴다
        LocalDate day = runEntity.getScheduledFor().toLocalDate();
        List<RunEntity> dayRuns = runRepository.findByJobAndScheduledForGreaterThanEqualAndScheduledForLessThanOrderByScheduledForAscRunIdDesc(
                JOB , day.atStartOfDay() , day.plusDays( 1 ).atStartOfDay() );
        List<LocalDateTime> seenTimes = new ArrayList<>();
        List<RunDto> rounds = new ArrayList<>();
        for( RunEntity dayRun : dayRuns ){
            if( seenTimes.contains( dayRun.getScheduledFor() ) ){ continue; }
            seenTimes.add( dayRun.getScheduledFor() );
            rounds.add( RunDto.from( dayRun , null , false ) );
        }

    //  4. 묶을 범위의 글 수와 채널 수 ( 서버3 에 준 글과 같은 범위 , [2] 를 그대로 쓴다 )
        List<MessageDto> rangeMessages = findMessages( runEntity.getScheduledFor() );
        Set<Long> channelIds = new HashSet<>();
        for( MessageDto messageDto : rangeMessages ){
            channelIds.add( messageDto.getChannelId() );
        }

    //  5. 한 묶음으로
        return IssueRunDto.builder()
                .runId( runEntity.getRunId() )
                .scheduledFor( runEntity.getScheduledFor() )
                .status( runEntity.getStatus() )
                .createdAt( runEntity.getCreatedAt() )
                .channelCount( channelIds.size() )
                .messageCount( rangeMessages.size() )
                .rounds( rounds )
                .issues( issueDtos )
                .build();
    }


//  [5] 에서 쓰는 것 : 이 회차의 이슈와 이슈마다 묶은 글 ( 원문 연결과 글을 한 번씩만 꺼낸다 )
    private List<IssueDto> findIssues( Long runId ){

    //  1. 이슈 ( 순위 순서 ) , 없으면 빈 목록 ( 자료 없음 · 실패 회차 )
        List<IssueEntity> issueEntities = issueRepository.findByRunIdOrderByRankingAsc( runId );
        List<IssueDto> issueDtos = new ArrayList<>();
        if( issueEntities.isEmpty() ){ return issueDtos; }

    //  2. 이슈 20개의 원문 연결을 한 번에 ( where issue_id in ( ... ) )
        List<Long> issueIds = new ArrayList<>();
        for( IssueEntity issueEntity : issueEntities ){
            issueIds.add( issueEntity.getIssueId() );
        }
        List<CitationEntity> citationEntities = citationRepository.findByIssueIdIn( issueIds );

    //  3. 연결은 CitationId ( 이슈 번호 + 글 번호 ) 로 Set 에 담아 두고 , 연결된 글은 한 번에 최근 것부터 꺼낸다
    //     Set 은 같은 값을 한 번만 담는 목록 , contains( ) 로 들어 있는지 바로 본다 ( 두 칸 값이 같으면 같은 키 : CitationId 의 @EqualsAndHashCode )
        Set<CitationId> links = new HashSet<>();
        List<Long> messageIds = new ArrayList<>();
        for( CitationEntity citationEntity : citationEntities ){
            links.add( new CitationId( citationEntity.getIssueId() , citationEntity.getMessageId() ) );
            messageIds.add( citationEntity.getMessageId() );
        }
        List<MessageEntity> messageEntities = messageRepository.findByMessageIdInOrderByPostedAtDesc( messageIds );

    //  4. 이슈마다 : 최근 글부터 돌면서 이 이슈에 묶인 글만 담는다 ( 그래서 맨 앞이 대표 글 )
        for( IssueEntity issueEntity : issueEntities ){
            List<MessageDto> messageDtos = new ArrayList<>();
            for( MessageEntity messageEntity : messageEntities ){
                if( links.contains( new CitationId( issueEntity.getIssueId() , messageEntity.getMessageId() ) ) ){
                    messageDtos.add( MessageDto.from( messageEntity ) );
                }
            }
            issueDtos.add( IssueDto.from( issueEntity , messageDtos ) );
        }
        return issueDtos;
    }

}
