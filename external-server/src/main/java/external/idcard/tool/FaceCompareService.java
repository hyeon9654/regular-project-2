package external.idcard.tool;

import external.idcard.IdCardErrorCode;
import external.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.rekognition.RekognitionClient;
import software.amazon.awssdk.services.rekognition.model.CompareFacesMatch;
import software.amazon.awssdk.services.rekognition.model.CompareFacesRequest;
import software.amazon.awssdk.services.rekognition.model.InvalidParameterException;

// AWS에 셀카와 신분증 사진을 보내 닮은 점수를 받는 곳
@Slf4j
@Service
@RequiredArgsConstructor
public class FaceCompareService {

    private final RekognitionClient faceClient;                              // 얼굴 비교용 클라이언트 (AwsClientConfig)

    // 셀카와 신분증 사진 → 가장 높은 닮은 점수 (0~100, 닮은 얼굴이 없으면 0)
    public float compare(byte[] selfie, byte[] cardPhoto) {
        CompareFacesRequest request = CompareFacesRequest.builder()          //  CompareFacesRequest: 얼굴 비교 요청서
                .sourceImage(image -> image.bytes(SdkBytes.fromByteArray(selfie)))     // 기준 사진: 가장 큰 얼굴 하나만 씀, SdkBytes: AWS가 받는 바이트 모양
                .targetImage(image -> image.bytes(SdkBytes.fromByteArray(cardPhoto)))  // 비교할 사진: 안에 있는 얼굴을 모두 비교
                .similarityThreshold(0F)                                     // 점수가 낮아도 모두 받기 (안 적으면 80점 미만은 안 옴)
                .build();
        try {
            float best = 0;                                                  // 지금까지 가장 높은 점수
            for (CompareFacesMatch match : faceClient.compareFaces(request).faceMatches()) {  // AWS를 부르고, 비교한 얼굴을 하나씩
                best = Math.max(best, match.similarity());                   // similarity: 닮은 점수, 더 높은 쪽을 남김
            }
            return best;
        } catch (InvalidParameterException error) {                          // 셀카에 얼굴이 없을 때 AWS가 주는 에러
            throw new BusinessException(IdCardErrorCode.FACE_NOT_FOUND);     // 422
        } catch (SdkException error) {                                       // SdkException: 키 없음, 권한 없음, 시간 초과 등 나머지 모두
            log.warn("얼굴 비교 실패: {}", error.getMessage());                // 원인은 서버 로그에만 남김
            throw new BusinessException(IdCardErrorCode.FACE_FAILED);        // 502
        }
    }
}