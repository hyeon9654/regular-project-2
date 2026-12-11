package external.market.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import external.market.model.dto.IndicatorDto;
import external.market.model.entity.IndicatorEntity;
import external.market.model.entity.RunEntity;
import external.market.model.repository.IndicatorRepository;
import external.market.model.repository.RunRepository;

import lombok.RequiredArgsConstructor;

/*
    시장 값 저장과 조회

    [1] ECOS , KRX 수집이 받은 값을 run ( 작업 회차 ) 한 줄과 함께 저장한다
    [2] 같은 항목 , 같은 거래일 값이 이미 있으면 넣지 않는다 ( 표에 unique 제약이 있다 )
        ECOS 는 7일치를 받으므로 앞에서 받은 날이 다시 온다
    [3] 결과 ( run.status )
        실패      : 바깥 API 에서 받다가 오류 ( 받은 것까지는 저장한다 )
        자료 없음 : 받으려던 거래일 값이 아직 다 오지 않음 ( 다른 날의 새 값은 저장한다 )
        성공      : 받으려던 거래일 값이 다 옴 ( 앞에서 이미 저장했어도 성공 )
        받으려던 거래일 값이 다 왔는지는 수집하는 쪽이 알려 준다 ( ECOS 는 항목 5개 모두 , KRX 는 업종 값 )
    [4] 30분마다 다시 확인 ( RunService ) 했는데 그대로 자료 없음이고 새 값도 없으면 회차 줄을 남기지 않는다
        새 값이 오거나 오류가 났을 때만 줄을 남겨서 , 작업 기록 ( 최근 10줄 ) 이 다시 확인 줄로 차지 않게 한다
    [5] T1 오늘 화면에 보낼 최근 시장 값 조회
*/

@Service
@RequiredArgsConstructor
public class IndicatorService {

//  T1 오늘 화면의 ECOS 항목 ( EcosService 가 받는 5개와 같고 , 화면 칸 순서대로 )
    public static final List<String> ECOS_CODES = List.of( "KOSPI" , "KOSDAQ" , "FRGN_NET" , "USDKRW" , "KTB3Y" );

    private final RunRepository runRepository;
    private final IndicatorRepository indicatorRepository;


//  [1] 회차와 값 저장
//  failed   : 바깥 API 에서 받다가 오류가 났는지
//  complete : 받으려던 거래일 값이 다 왔는지
//  recheck  : 30분마다 다시 확인한 것인지
//  @Transactional : 안의 저장이 모두 되거나 , 하나라도 실패하면 모두 되돌린다
    @Transactional
    public Map<String,Object> save( String job , LocalDateTime scheduledFor , boolean failed , boolean complete , boolean recheck , List<IndicatorDto> dtoList ){

    //  1. 아직 없는 값만 고르기
        List<IndicatorDto> newList = new ArrayList<>();
        for( IndicatorDto dto : dtoList ){
            if( indicatorRepository.existsByCodeAndTradeDate( dto.getCode() , dto.getTradeDate() ) == false ){
                newList.add( dto );
            }
        }

    //  2. 결과 정하기
        String status = "성공";
        if( failed ){ status = "실패"; }
        else if( complete == false ){ status = "자료 없음"; }

    //  3. 결과 ( 로그와 시험에서 본다 )
        Map<String,Object> result = new HashMap<>();
        result.put( "job" , job );
        result.put( "status" , status );
        result.put( "received" , dtoList.size() );     // 받은 값 수
        result.put( "saved" , newList.size() );        // 새로 넣은 값 수

    //  4. 다시 확인했는데 그대로 자료 없음이고 새 값도 없으면 , 회차 줄 없이 끝낸다
        if( recheck && status.equals( "자료 없음" ) && newList.size() == 0 ){
            return result;
        }

    //  5. 회차 한 줄 저장 ( 저장하면 run_id 가 정해진다 )
        RunEntity run = RunEntity.builder()
                .job( job )
                .scheduledFor( scheduledFor )
                .status( status )
                .build();
        runRepository.save( run );

    //  6. 새 값 저장 ( 어느 회차에 받았는지 run_id 를 함께 넣는다 )
        for( IndicatorDto dto : newList ){
            indicatorRepository.save( dto.toEntity( run.getRunId() ) );
        }

        return result;
    }


//  [5] 최근 시장 값 ( T1 오늘 )
//      ECOS 는 항목마다 최근 거래일 값 2개 ( 화면이 앞 거래일보다 얼마나 바뀌었는지 계산한다 )
//      KRX 는 업종 값이 가장 최근에 온 거래일 하루치 ( 등락률이 높은 순서 , 맨 앞이 업종 1위 )
//      값이 없는 항목은 빼고 보낸다 ( 화면이 '없음' 으로 보여 준다 )
    public List<IndicatorDto> findRecent(){

    //  1. ECOS 항목마다 최근 2개 ( 항목마다 마지막 거래일이 다를 수 있다 : 원/달러 , 국고채는 그날 값이 먼저 온다 )
        List<IndicatorDto> dtoList = new ArrayList<>();
        for( String code : ECOS_CODES ){
            for( IndicatorEntity indicatorEntity : indicatorRepository.findTop2ByCodeOrderByTradeDateDesc( code ) ){
                dtoList.add( IndicatorDto.from( indicatorEntity ) );
            }
        }

    //  2. KRX 업종 값이 가장 최근에 온 거래일 ==>> 그날 업종 값 모두
        Optional<IndicatorEntity> latest = indicatorRepository.findTopBySourceOrderByTradeDateDesc( "KRX" );
        if( latest.isPresent() ){
            for( IndicatorEntity indicatorEntity : indicatorRepository.findBySourceAndTradeDateOrderByValueDesc( "KRX" , latest.get().getTradeDate() ) ){
                dtoList.add( IndicatorDto.from( indicatorEntity ) );
            }
        }

        return dtoList;
    }

}
