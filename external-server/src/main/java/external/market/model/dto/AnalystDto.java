package external.market.model.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/*
    로그인한 직원의 시황 사용자 정보 ( 12-22 , GET /api/staff/market/me )
    직원 웹이 업무 화면에 시황 터미널 버튼을 보일지 , 시황 화면에 들어오게 할지 정할 때 쓴다
    초대됐으면 { userId : 1 , role : "관리자" } , 초대되지 않았으면 403 과 { admins : [ "테스트 직원 1 ( TEST-001 )" ] } ( 초대를 부탁할 시황 관리자 )
*/

@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class AnalystDto {

    private Long userId;            // 시황 사용자 번호
    private String role;            // 권한 : 관리자 , 사용자
    private List<String> admins;    // 초대되지 않았을 때만 , 시황 관리자 "이름 ( 사번 )"

}
