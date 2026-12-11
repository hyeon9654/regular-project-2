package external.idcard.tool;

import external.idcard.IdCardErrorCode;
import external.common.exception.BusinessException;
import external.idcard.dto.VisionRequest;
import external.idcard.dto.VisionResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;

// 구글 Vision에 사진을 보내 글자를 받는 곳
@Component
@RequiredArgsConstructor
public class VisionReader {

    private final RestClient visionClient;                             // 구글용 클라이언트 (VisionClientConfig, 필드 이름으로 골라짐)

    // 사진 → 구글이 읽은 글자와 위치 (글자가 없으면 빈 값)
    public VisionResponse.FullText read(byte[] imageBytes) {
        VisionResponse response;
        try {
            response = visionClient.post()
                    .uri("/images:annotate")                        // 구글 Vision 글자 읽기 주소
                    .body(VisionRequest.of(imageBytes))                // 사진 → 요청 JSON
                    .retrieve()                                        // 보내고 받기 (4xx·5xx면 예외)
                    .body(VisionResponse.class);                       // 응답 JSON → DTO
        } catch (RestClientException error) {                          // 키 틀림(400·403), 연결 실패, 시간 초과 모두
            throw new BusinessException(IdCardErrorCode.READ_FAILED);  // 502
        }
        if (response == null || response.responses() == null || response.responses().isEmpty()) {
            throw new BusinessException(IdCardErrorCode.READ_FAILED);  // 답이 비었음 → 502
        }
        VisionResponse.Item item = response.responses().get(0);        // 사진 1장을 보냈으니 첫 결과, responses()는 구글 JSON의 칸 이름 (바꿀수 없음)
        if (item.error() != null) {                                    // 이 사진만 실패 (깨진 파일 등)
            throw new BusinessException(IdCardErrorCode.READ_FAILED);  // 502
        }
        if (item.fullTextAnnotation() == null) {                       // 글자가 하나도 없음 (흰 종이)
            return new VisionResponse.FullText("", List.of());         // 빈 글자 → 파서가 빈 상자 → 서비스가 422
        }
        return item.fullTextAnnotation();                              // 글자 + 위치
    }
}