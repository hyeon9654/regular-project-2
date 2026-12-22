package external.market.service;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;

import external.common.log.LoginPerson;
import external.market.model.dto.AnalystDto;
import external.market.model.entity.AnalystEntity;
import external.market.model.repository.AnalystRepository;

import lombok.RequiredArgsConstructor;

/*
    시황 사용자 확인 ( 초대제 , market.analyst )
    /api/staff/** 주소는 팀 SecurityConfig 에서 직원 ( STAFF ) 로그인만 들어온다 ==>> 시황 컨트롤러가 여기서 한 번 더 거른다

    [1] 누구 : 로그인 토큰의 직원 번호 ==>> 직원 표의 사번 ==>> 시황 사용자 , 초대되지 않은 직원은 null ( 컨트롤러가 403 )
    [2] 관리자 : 초대된 사용자 중 권한이 관리자인지 ( T6 관리 화면에서 바꾸는 일 : 채널 · 휴장일 · 다시 실행 )
*/

@Service
@RequiredArgsConstructor
public class AnalystService {

//  T6 에서 바꾸기를 할 수 있는 권한 ( analyst.role 이 이 값이 아니면 사용자 )
    public static final String ADMIN = "관리자";

    private final AnalystRepository analystRepository;


//  로그인한 직원의 시황 사용자 줄 ( 직원 로그인이 아니거나 초대되지 않았으면 빈 Optional )
    private Optional<AnalystEntity> findNow(){
        Long employeeId = LoginPerson.findNow().employeeId();
        if( employeeId == null ){ return Optional.empty(); }
        return analystRepository.findByEmployeeId( employeeId );
    }


//  [1] 로그인한 직원의 시황 사용자 번호 ( 직원 로그인이 아니거나 초대되지 않았으면 null )
    public Long findUserId(){
        Optional<AnalystEntity> optional = findNow();
        if( optional.isEmpty() ){ return null; }
        return optional.get().getUserId();
    }


//  [1-1] 로그인한 직원의 시황 사용자 번호와 권한 ( 12-22 직원 웹 시황 터미널 버튼 , 초대되지 않았으면 null )
    public AnalystDto findMe(){
        Optional<AnalystEntity> optional = findNow();
        if( optional.isEmpty() ){ return null; }
        return AnalystDto.builder().userId( optional.get().getUserId() ).role( optional.get().getRole() ).build();
    }


//  [1-2] 시황 관리자 "이름 ( 사번 )" 목록 ( 12-22 초대되지 않은 직원에게 누구에게 부탁할지 안내 )
    public List<String> findAdminNames(){
        return analystRepository.findAdminNames();
    }


//  [2] 로그인한 직원이 시황 관리자인지 ( 초대되지 않았거나 사용자면 false )
    public boolean isAdmin(){
        Optional<AnalystEntity> optional = findNow();
        if( optional.isEmpty() ){ return false; }
        return ADMIN.equals( optional.get().getRole() );
    }
}
