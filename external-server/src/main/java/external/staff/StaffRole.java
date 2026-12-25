package external.staff;

import java.time.LocalDateTime;

import org.springframework.stereotype.Component;

import external.common.exception.BusinessException;
import external.common.exception.CommonErrorCode;
import external.common.log.LoginPerson;
import external.employee.RoleEntity;
import external.employee.RoleRepository;
import lombok.RequiredArgsConstructor;

/*
    직원 직급 확인 ( 거래내역 조회 · 접속 기록 화면이 같이 쓴다 )
    토큰의 role 은 모두 STAFF 라서 , 사원 · 팀장은 DB1 role 표의 지금 직급으로 가른다
*/
@Component
@RequiredArgsConstructor
public class StaffRole {

    private final RoleRepository roleRepository;

//  지금 직급 ( 사원 , 팀장 ) , 직원 토큰이 아니거나 지금 직급이 없으면 ( 퇴사 등 ) 403
    public String requireAny(){
        Long employeeId = LoginPerson.findNow().employeeId();
        if( employeeId == null ){ throw new BusinessException( CommonErrorCode.FORBIDDEN ); }
        return roleRepository.findNowRole( employeeId , LocalDateTime.now() )
                .map( RoleEntity::getRole )
                .orElseThrow( () -> { return new BusinessException( CommonErrorCode.FORBIDDEN ); } );
    }

//  팀장만 , 아니면 403
    public void requireLeader(){
        if( "팀장".equals( requireAny() ) == false ){ throw new BusinessException( CommonErrorCode.FORBIDDEN ); }
    }
}
