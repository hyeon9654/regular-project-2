package external.market.service;

import java.time.LocalDate;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import external.market.model.dto.HolidayDto;
import external.market.model.entity.HolidayEntity;
import external.market.model.repository.HolidayRepository;

import lombok.RequiredArgsConstructor;

/*
    휴장일 ( 관리 화면 T6 휴장일 )

    [1] 오늘부터 앞으로 올 휴장일 조회
    [2] 휴장일 추가 ( 넣는 즉시 거래일 계산 TradeDayService 에 반영된다 )
    [3] 휴장일 삭제 ( 잘못 넣은 날짜를 지운다 , 지우는 즉시 거래일 계산에도 반영된다 )
*/

@Service
@RequiredArgsConstructor
@Transactional
public class HolidayService {

    private final HolidayRepository holidayRepository;
    private final TradeDayService tradeDayService;


//  [1] 오늘부터 앞으로 올 휴장일 ( 지난 휴장일은 빼고 날짜 순서 )
    public List<HolidayDto> findUpcoming(){

    //  1. 오늘 ( 한국 날짜 )
        LocalDate today = tradeDayService.today();

    //  2. DB 에서 오늘 포함 앞으로 올 휴장일
        List<HolidayEntity> holidayEntities = holidayRepository.findByTradeDateGreaterThanEqualOrderByTradeDateAsc( today );

    //  3. 엔티티 ==>> DTO
        List<HolidayDto> holidayDtos = holidayEntities.stream().map( ( entity ) -> { return HolidayDto.from( entity ); } ).toList();

        return holidayDtos;
    }


//  [2] 휴장일 추가 ( 더했으면 true , 날짜가 없거나 사유가 비었거나 이미 있는 날짜면 false )
    public boolean save( HolidayDto holidayDto ){

    //  1. 날짜가 없으면 안 된다
        if( holidayDto.getTradeDate() == null ){ return false; }

    //  2. 사유 : 앞뒤 빈칸을 빼고 , 비었거나 50자를 넘으면 안 된다 ( 표의 칸 길이 50 )
        String name = holidayDto.getName() == null ? "" : holidayDto.getName().trim();
        if( name.isEmpty() || name.length() > 50 ){ return false; }

    //  3. 이미 휴장일인 날짜면 안 된다 ( 날짜가 번호라서 save 는 같은 날짜를 덮어쓴다 , 그래서 먼저 확인 )
        if( holidayRepository.existsById( holidayDto.getTradeDate() ) ){ return false; }

    //  4. 저장
        holidayRepository.save( new HolidayEntity( holidayDto.getTradeDate() , name ) );
        return true;
    }


//  [3] 휴장일 삭제 ( 지웠으면 true , 날짜가 없거나 지난 날짜이거나 없는 휴장일이면 false )
//      지난 휴장일은 지난 회차의 앞 거래일 계산에 쓰여서 남긴다 ( 화면도 오늘부터 보여 주므로 오늘부터만 지운다 )
    public boolean delete( LocalDate tradeDate ){

    //  1. 날짜가 와야 한다
        if( tradeDate == null ){ return false; }

    //  2. 지난 날짜는 지우지 않는다 ( 오늘은 지울 수 있다 )
        if( tradeDate.isBefore( tradeDayService.today() ) ){ return false; }

    //  3. 휴장일이 아닌 날짜면 지울 것이 없다
        if( holidayRepository.existsById( tradeDate ) == false ){ return false; }

    //  4. 지우기 ( delete from market.holiday where trade_date = ? )
        holidayRepository.deleteById( tradeDate );
        return true;
    }

}
