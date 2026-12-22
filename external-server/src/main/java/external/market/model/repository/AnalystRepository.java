package external.market.model.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import external.market.model.entity.AnalystEntity;

@Repository
public interface AnalystRepository extends JpaRepository<AnalystEntity, Long> {

//  로그인한 직원 ( 토큰의 직원 번호 ) 이 시황에 초대된 사용자인지
//  토큰에는 직원 번호 ( employee_id ) 만 있고 시황 표는 사번 ( employee_no ) 으로 초대해서 , 직원 표와 이어서 찾는다
//  @Query ( nativeQuery = true ) : 메소드 이름 대신 SQL 을 직접 적는다 ( 다른 스키마 public.employee 와 잇기 위해 )
//  :employeeId 자리에 @Param( "employeeId" ) 값이 들어간다 , 없으면 빈 Optional
    @Query ( value = "select a.* from market.analyst a join public.employee e on e.employee_no = a.employee_no where e.employee_id = :employeeId" ,
             nativeQuery = true )
    Optional<AnalystEntity> findByEmployeeId( @Param( "employeeId" ) Long employeeId );

//  12-22 시황 관리자 이름과 사번 ( 초대되지 않은 직원에게 누구에게 초대를 부탁할지 알려 줄 때 , 초대한 순서대로 )
//  select e.name || ' ( ' || ... : 직원 표의 이름과 시황 표의 사번을 이어 "테스트 직원 1 ( TEST-001 )" 모양 글자 하나로
    @Query ( value = "select e.name || ' ( ' || a.employee_no || ' )' from market.analyst a join public.employee e on e.employee_no = a.employee_no where a.role = '관리자' order by a.user_id" ,
             nativeQuery = true )
    List<String> findAdminNames();
}
