package external.idcard.tool;

import external.idcard.IdCardErrorCode;
import external.common.exception.BusinessException;
import net.coobird.thumbnailator.Thumbnails;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import org.springframework.web.multipart.MultipartFile;
import java.util.Set;

// 사진을 똑바로 세우고 크기를 줄여 새 jpg로 만드는 곳
@Service
public class PhotoFixer {

    private static final int MAX_SIDE = 2000;              // 긴 변 최대 길이 (px)
    private static final long MAX_PIXELS = 60_000_000L;    // 가로×세로 최대 (펼치면 메모리를 많이 써서 막음)
    private static final Set<String> IMAGE_TYPES = Set.of("image/jpeg", "image/png");  // 받는 사진 종류

    // 앱이 올린 파일 확인하고 바로잡기 (신분증과 셀카가 같이 씀)
    public byte[] fix(MultipartFile image) {
        return fix(getBytes(image));      // 파일 → 바이트 → 똑바로 세우고 줄인 새 jpg
    }

    // 사진 바로잡기 (사진이 아니거나 너무 크면 400)
    byte[] fix(byte[] photo) {
        try {
            double ratio = findRatio(photo);                          // 줄일 비율 (1.0이면 그대로)
            ByteArrayOutputStream result = new ByteArrayOutputStream();   // 새 사진을 담을 메모리 (파일로 안 남김)
            Thumbnails.of(new ByteArrayInputStream(photo))   // 이 사진으로 할게요       (재료 넣기)
                    .scale(ratio)                            // 크기는 이만큼 줄여 주세요  (주문)
                    .imageType(BufferedImage.TYPE_INT_RGB)   // 투명한 부분 없이요        (주문)
                    .outputFormat("jpg")                     // jpg로 주세요             (주문)
                    .outputQuality(0.85)                     // 화질은 85%로요           (주문)
                    .toOutputStream(result);                 // 이제 만들어서 result에 담아 주세요 (완성)
            return result.toByteArray();
        } catch (IOException | IllegalArgumentException error) {      // 깨진 사진이거나 사진이 아님
            throw new BusinessException(IdCardErrorCode.IMAGE_WRONG);
        }
    }

    // 줄일 비율 구하기 (사진을 펼치지 않고 가로·세로만 읽음)
    private double findRatio(byte[] photo) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(photo))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);   // 자바 제공: 이 사진을 읽을 수 있는 도구 찾기
            if (!readers.hasNext()) {                                 // 읽을 도구가 없음 = 사진이 아님
                throw new BusinessException(IdCardErrorCode.IMAGE_WRONG);
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input);                               // 읽을 사진 넣기
                long width = reader.getWidth(0);                      // 첫 번째 그림의 가로
                long height = reader.getHeight(0);                    // 세로
                if (width * height > MAX_PIXELS) {
                    throw new BusinessException(IdCardErrorCode.IMAGE_WRONG);
                }
                return Math.min(1.0, (double) MAX_SIDE / Math.max(width, height));   // 작은 사진은 키우지 않음
            } finally {
                reader.dispose();                                     // 다 쓴 도구 정리
            }
        }
    }

    // 사진 확인 → 바이트 (비었거나 jpg·png가 아니면 400)
    private byte[] getBytes(MultipartFile image) {
        if (image == null || image.isEmpty()                        // 파일이 안 왔거나 0바이트
                || image.getContentType() == null                    // 이름표가 없음 (Set.of는 null을 물으면 에러라서 먼저 막음)
                || !IMAGE_TYPES.contains(image.getContentType())) { // jpg·png가 아님
            throw new BusinessException(IdCardErrorCode.IMAGE_WRONG);
        }
        try {
            return image.getBytes();                               // MultipartFile: 앱이 올린 파일, getBytes로 내용 꺼냄
        } catch (IOException error) {                              // 파일을 읽다 실패
            throw new BusinessException(IdCardErrorCode.IMAGE_WRONG);
        }
    }
}