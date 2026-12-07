package external.market.service;

import java.time.LocalDate;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import external.market.model.dto.HolidayDto;
import external.market.model.entity.HolidayEntity;
import external.market.model.repository.HolidayRepository;

import lombok.RequiredArgsConstructor;

//  휴장일 조회 ( 관리 화면 T6 휴장일 )
@Service
@RequiredArgsConstructor
@Transactional
public class HolidayService {

    private final HolidayRepository holidayRepository;
    private final TradeDayService tradeDayService;

//  오늘부터 앞으로 올 휴장일 ( 지난 휴장일은 빼고 날짜 순서 )
    public List<HolidayDto> findUpcoming(){

    //  1. 오늘 ( 한국 날짜 )
        LocalDate today = tradeDayService.today();

    //  2. DB 에서 오늘 포함 앞으로 올 휴장일
        List<HolidayEntity> holidayEntities = holidayRepository.findByTradeDateGreaterThanEqualOrderByTradeDateAsc( today );

    //  3. 엔티티 ==>> DTO
        List<HolidayDto> holidayDtos = holidayEntities.stream().map( ( entity ) -> { return HolidayDto.from( entity ); } ).toList();

        return holidayDtos;
    }

}
