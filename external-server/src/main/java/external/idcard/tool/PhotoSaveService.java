package external.idcard.tool;

import external.idcard.HiddenPhoto;
import external.idcard.IdCardErrorCode;
import external.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;

// 뒷자리를 가린 신분증 사진을 S3에 올리는 곳
@Slf4j
@Service
@RequiredArgsConstructor
public class PhotoSaveService {

    private final S3Client photoClient;                                // S3에 올리는 클라이언트 (AwsClientConfig)

    @Value("${idcard.bucket:}")                       // 설정 파일의 버킷 이름 (없으면 빈 글자)
    private String bucket;                                             // 사진을 넣을 버킷

    // 가린 사진 올리기 → S3 안의 위치 돌려주기
    public String save(HiddenPhoto card) {
        String photoKey = "idcard/" + card.cardId() + ".jpg";          // 1. S3 안의 위치 (권한을 준 idcard/ 아래)
        try {
            photoClient.putObject(request -> request                   // 2. putObject: S3에 파일 하나 올리기
                            .bucket(bucket)                            // 어느 버킷에
                            .key(photoKey)                             // 어느 위치에
                            .contentType("image/jpeg"),                // 파일 종류는 jpg
                    RequestBody.fromBytes(card.photo()));              // AWS 제공 RequestBody: 올릴 내용(사진)을 담는다
        } catch (SdkException error) {                                 // 키 없음, 권한 없음, 시간 초과 등
            log.warn("신분증 사본 저장 실패: {}", error.getMessage());     // 원인은 서버 로그에만 남김
            throw new BusinessException(IdCardErrorCode.PHOTO_SAVE_FAILED);   // 502
        }
        return photoKey;                                               // 3. DB1에 적을 위치
    }
}