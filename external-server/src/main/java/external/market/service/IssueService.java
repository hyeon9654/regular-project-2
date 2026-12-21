package external.market.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import external.market.model.dto.IssueDto;
import external.market.model.dto.IssueRunDto;
import external.market.model.dto.JobDto;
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
    이슈 묶기 ( 서버3 시황 , ai-server 의 market 과 주고받기 , 12-14 HTTP 에서 Redis 로 옮김 )

    [1] 시황 Redis 설정이 있는지 ( 설정 ai.jobs.redis.url , 없는 팀원 컴퓨터에서는 06:05 ~ 18:05 10분마다 예약이 쉰다 )
    [2] 묶을 글 주기 : 그 회차 범위에 올라온 텔레그램 글 ( 서버3 이 Redis 요청 messages 로 묻는다 , MarketRequestService )
        12-22 범위는 앞 거래일 같은 시각부터 회차 시각까지 ( 하루치 , TelegramService.issueSince ) ==>> 거래일 계산은 서버1 에만 있다
    [3] 결과 저장 : 서버3 이 작업 큐 결과 칸에 쓴 결과를 run 1줄 , issue , citation 으로 한 번에 저장한다 ( MarketJobResults 가 부른다 )
        결과가 없거나 모양이 틀리면 그 회차를 실패로 남긴다
    [4] 묶기 부탁 : 서버3 담당자 작업 큐 ( 종류 market , 번호 active ) 에 { runId , scheduledFor , submittedAt } 을 넣는다
        06:05 ~ 18:05 10분마다 예약 , T6 다시 실행 , 앞 회차가 아직 안 끝났으면 거절된다 ( 한 번에 한 회차만 )
    [5] T2 이슈 Top 20 조회 : 한 회차의 이슈를 순위 순서로 , 이슈마다 묶은 글을 최근 글부터 ( 맨 앞이 대표 글 )
        회차를 고르지 않으면 가장 최근에 성공한 회차 , 같은 날 회차들과 묶을 범위의 글 수 · 채널 수도 함께 준다
        12-22 이슈마다 앞 회차 ( 그 앞에 성공한 회차 ) 순위도 준다 ( 묶은 글이 절반 이상 겹치는 이슈 , 없으면 새 이슈 )
*/

@Slf4j
@Service
@RequiredArgsConstructor
public class IssueService {

//  작업 이름 ( run.job ) , 작업 큐 종류 ( 서버3 job_worker.py 와 같아야 한다 )
    public static final String JOB = "이슈 묶기";
    public static final String KIND = "market";

//  서버3 이 보낼 수 있는 결과
    private static final List<String> STATUSES = List.of( "성공" , "자료 없음" , "실패" );

//  앞 회차와 같은 이슈로 보는 기준 : 묶은 글이 작은 쪽 글 수의 절반 이상 겹침 ( 서버3 시황 이 제목을 물려받는 기준과 같다 )
    private static final double SAME_RATE = 0.5;

    private final RunRepository runRepository;
    private final IssueRepository issueRepository;
    private final CitationRepository citationRepository;
    private final MessageRepository messageRepository;
    private final TelegramService telegramService;
    private final MarketJobService marketJobService;


//  [1] 시황 Redis 설정이 있는지
    public boolean hasJobQueue(){
        return marketJobService.enabled();
    }


//  [2] 묶을 글 ( 서버3 이 묻는다 , 올라온 순서대로 )
    public List<MessageDto> findMessages( LocalDateTime scheduledFor ){

    //  1. 범위 : 앞 거래일 같은 시각부터 회차 시각 앞까지 ( 하루치 )
        LocalDateTime start = telegramService.issueSince( scheduledFor );

    //  2. DB 에서 꺼내기
        List<MessageEntity> messageEntities = messageRepository.findByPostedAtGreaterThanEqualAndPostedAtLessThanOrderByPostedAtAsc( start , scheduledFor );

    //  3. 엔티티 ==>> DTO
        List<MessageDto> messageDtos = new ArrayList<>();
        for( MessageEntity messageEntity : messageEntities ){
            messageDtos.add( MessageDto.from( messageEntity ) );
        }
        return messageDtos;
    }


//  [3] 작업 큐 결과 저장 ( MarketJobResults 가 부른다 )
//      결과가 없거나 ( 서버3 이 3번 다 실패 , 1시간 넘게 안 끝남 ) , 회차 시각이 다르거나 , 모양이 틀리면 그 회차를 실패로 남긴다
//  @Transactional : 회차 , 이슈 , 원문 연결이 모두 들어가거나 , 하나라도 실패하면 모두 되돌린다
    @Transactional
    public void applyResult( JobDto jobDto , IssueRunDto issueRunDto ){
        if( issueRunDto != null && jobDto.getScheduledFor().equals( issueRunDto.getScheduledFor() ) && save( issueRunDto , jobDto.getRunId() ) ){ return; }
        save( IssueRunDto.builder().scheduledFor( jobDto.getScheduledFor() ).status( "실패" ).build() , jobDto.getRunId() );
    }

//  결과 저장 ( 저장했으면 true , 결과 모양이 틀리면 false , 시험에서도 부른다 )
    @Transactional
    public boolean save( IssueRunDto issueRunDto ){
        return save( issueRunDto , null );
    }

//  runId : 미리 받아 둔 run 번호 ( null 이면 새 번호 )
    private boolean save( IssueRunDto issueRunDto , Long runId ){

    //  1. 회차 시각과 결과가 있어야 한다
        if( issueRunDto == null || issueRunDto.getScheduledFor() == null ){ return false; }
        if( issueRunDto.getStatus() == null || STATUSES.contains( issueRunDto.getStatus() ) == false ){ return false; }
        List<IssueDto> issueDtos = issueRunDto.getIssues();
        if( issueDtos == null ){ issueDtos = new ArrayList<>(); }

    //  2. 성공이면 이슈가 있어야 하고 , 자료 없음 · 실패면 이슈가 없어야 한다
        boolean success = issueRunDto.getStatus().equals( "성공" );
        boolean hasIssue = issueDtos.size() > 0;
        if( success != hasIssue ){ return false; }

    //  3. 이슈마다 순위 , 제목 , 점수 , 묶은 글이 있어야 한다
        Set<Long> messageIds = new HashSet<>();
        for( IssueDto issueDto : issueDtos ){
            if( issueDto == null || issueDto.getRanking() == null || issueDto.getScore() == null ){ return false; }
            if( issueDto.getTitle() == null || issueDto.getTitle().isBlank() ){ return false; }
            if( issueDto.getMessageIds() == null || issueDto.getMessageIds().isEmpty() ){ return false; }
            messageIds.addAll( issueDto.getMessageIds() );
        }

    //  4. 묶은 글이 모두 DB 에 있어야 한다 ( 없는 글 번호면 citation 외래 키 오류 )
    //     select ... where message_id in ( ... ) 로 찾은 수 = 보낸 글 번호 수
        if( messageRepository.findAllById( messageIds ).size() != messageIds.size() ){ return false; }

    //  5. 회차 한 줄 저장 ( 미리 받아 둔 번호가 있으면 그 번호로 , 이미 있으면 저장이 끝난 결과라 그대로 끝 )
        if( runId == null ){
            runId = runRepository.save( RunEntity.builder()
                    .job( JOB )
                    .scheduledFor( issueRunDto.getScheduledFor() )
                    .status( issueRunDto.getStatus() )
                    .build() ).getRunId();
        }else if( marketJobService.insertRun( runId , JOB , issueRunDto.getScheduledFor() , issueRunDto.getStatus() ) == false ){
            return true;
        }

    //  6. 이슈 저장 , 이슈마다 묶은 글과 잇기 ( 같은 글 번호가 두 번 와도 한 줄만 )
        for( IssueDto issueDto : issueDtos ){
            IssueEntity issueEntity = issueRepository.save( issueDto.toEntity( runId ) );
            for( Long messageId : new LinkedHashSet<>( issueDto.getMessageIds() ) ){
                citationRepository.save( CitationEntity.builder()
                        .issueId( issueEntity.getIssueId() )
                        .messageId( messageId )
                        .build() );
            }
        }
        return true;
    }


//  [4] 서버3 에 묶기 부탁 ( 부탁했으면 true , 설정이 없거나 앞 회차가 아직 안 끝났으면 false )
    public boolean start( LocalDateTime scheduledFor ){
        return marketJobService.submit( KIND , scheduledFor );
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

    //  2. 이슈 ( 순위 순서 ) 와 이슈마다 묶은 글 , 앞 회차 순위 ( 그 앞에 성공한 회차 , 없으면 순위를 견주지 않는다 )
        Optional<RunEntity> previous = runRepository.findTopByJobAndStatusAndScheduledForLessThanOrderByScheduledForDescRunIdDesc(
                JOB , "성공" , runEntity.getScheduledFor() );
        Long previousRunId = previous.isPresent() ? previous.get().getRunId() : null;
        List<IssueDto> issueDtos = findIssues( runEntity.getRunId() , previousRunId );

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
                .previousScheduledFor( previous.isPresent() ? previous.get().getScheduledFor() : null )
                .issues( issueDtos )
                .build();
    }


//  [5] 에서 쓰는 것 : 이 회차의 이슈와 이슈마다 묶은 글 ( 원문 연결과 글을 한 번씩만 꺼낸다 ) , 앞 회차 순위 ( previousRunId 가 null 이면 모두 null )
    private List<IssueDto> findIssues( Long runId , Long previousRunId ){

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

    //  4. 앞 회차 이슈와 이슈마다 묶은 글 번호 ( 앞 회차가 없으면 빈 목록 )
        List<IssueEntity> previousIssues = new ArrayList<>();
        if( previousRunId != null ){ previousIssues = issueRepository.findByRunIdOrderByRankingAsc( previousRunId ); }
        Map<Long,Set<Long>> previousIds = toIdSets( previousIssues );

    //  5. 이슈마다 : 최근 글부터 돌면서 이 이슈에 묶인 글만 담는다 ( 그래서 맨 앞이 대표 글 ) , 앞 회차 순위
        for( IssueEntity issueEntity : issueEntities ){
            List<MessageDto> messageDtos = new ArrayList<>();
            Set<Long> ids = new HashSet<>();
            for( MessageEntity messageEntity : messageEntities ){
                if( links.contains( new CitationId( issueEntity.getIssueId() , messageEntity.getMessageId() ) ) ){
                    messageDtos.add( MessageDto.from( messageEntity ) );
                    ids.add( messageEntity.getMessageId() );
                }
            }
            Integer previousRanking = previousIds.isEmpty() ? null : findPrevious( ids , previousIssues , previousIds );
            issueDtos.add( IssueDto.from( issueEntity , messageDtos , previousRanking ) );
        }
        return issueDtos;
    }

//  이슈마다 묶은 글 번호 { 이슈 번호 : { 글 번호 ... } } ( 원문 연결을 한 번에 꺼낸다 )
    private Map<Long,Set<Long>> toIdSets( List<IssueEntity> issueEntities ){
        Map<Long,Set<Long>> idSets = new HashMap<>();
        if( issueEntities.isEmpty() ){ return idSets; }
        List<Long> issueIds = new ArrayList<>();
        for( IssueEntity issueEntity : issueEntities ){
            issueIds.add( issueEntity.getIssueId() );
            idSets.put( issueEntity.getIssueId() , new HashSet<>() );
        }
        for( CitationEntity citationEntity : citationRepository.findByIssueIdIn( issueIds ) ){
            idSets.get( citationEntity.getIssueId() ).add( citationEntity.getMessageId() );
        }
        return idSets;
    }

//  앞 회차에서 같은 이슈의 순위 ( 묶은 글이 작은 쪽의 절반 이상 겹치는 이슈 중 가장 많이 겹치는 것 , 없으면 null = 새 이슈 )
//  예 ) 이번 이슈 글 { 1 , 2 , 3 } , 앞 회차 2위 글 { 2 , 3 , 4 , 5 } ==>> 2개 겹침 / 작은 쪽 3개 = 0.67 ==>> 앞 회차 2위
    private Integer findPrevious( Set<Long> ids , List<IssueEntity> previousIssues , Map<Long,Set<Long>> previousIds ){
        Integer ranking = null;
        double best = 0;
        for( IssueEntity previous : previousIssues ){
            Set<Long> other = previousIds.get( previous.getIssueId() );
            if( ids.isEmpty() || other.isEmpty() ){ continue; }
            int same = 0;
            for( Long id : ids ){
                if( other.contains( id ) ){ same++; }
            }
            double rate = ( double ) same / Math.min( ids.size() , other.size() );
            if( rate >= SAME_RATE && rate > best ){
                best = rate;
                ranking = previous.getRanking();
            }
        }
        return ranking;
    }

}
