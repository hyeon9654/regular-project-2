package external.transfer.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// 처리중 요청을 이어 갈 때 받는 계좌 비밀번호다. 저장하지 않고 응답에도 넣지 않는다.
@Getter
@Setter
@NoArgsConstructor
public class TransferResumeRequest {
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String accountPassword;
}
