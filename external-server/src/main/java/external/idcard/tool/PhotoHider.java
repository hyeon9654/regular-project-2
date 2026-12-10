package external.idcard.tool;

import external.idcard.IdCardErrorCode;
import external.idcard.dto.VisionResponse;
import org.springframework.stereotype.Component;
import external.common.exception.BusinessException;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.awt.*;

// 사진에서 주민번호 뒷자리 검게 가리는 곳
@Component
public class PhotoHider {

    private static final int MORE = 5;  // 네모 사방으로 5px 더크게 마스킹 처리하기

    // 사진에서 네모들을 검게 칠한 새 사진 만들기
    public byte[] hide(byte[] photo, List<VisionResponse.Box> boxes) {
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(photo));   // ImageIO.read : 사진 열기 (칠할 수 있는 그림으로)
            Graphics2D pen = image.createGraphics();                    // createGraphics : 이 그림에 칠하는 붓
            pen.setColor(Color.BLACK);                                  // 검은색 고르기
            for (VisionResponse.Box box : boxes) {                      // 뒷자리 네모를 하나씩 (7번)
                pen.fill(makeArea(box));                                // 그 자리를 검게 채우기
            }
            pen.dispose();                                              // 다 쓴 붓 정리
            ByteArrayOutputStream result = new ByteArrayOutputStream(); // 새 사진을 담을 메모리 (파일로 안 남김)
            ImageIO.write(image, "jpg", result);             // 칠한 그림을 jpg로 만들어 result에 담기
            return result.toByteArray();                                // 사진 내용물(byte[])로 돌려주기
        } catch (IOException error) {                                   // 사진을 열거나 만들다 실패
            throw new BusinessException(IdCardErrorCode.IMAGE_WRONG);   // 400
        }
    }

    // 꼭짓점 4개 -> 칠할 네모 (왼쪽 위 점 + 가로 + 세로)
    private Rectangle makeArea(VisionResponse.Box box){
        int left = Integer.MAX_VALUE;
        int top = Integer.MAX_VALUE;
        int right = 0;
        int bottom = 0;

        for (VisionResponse.Point point : box.vertices()){
            int x = point.x() == null ? 0 : point.x();
            int y = point.y() == null ? 0 : point.y();
            left = Math.min(left, x);                          // 더 작은 쪽을 왼쪽으로
            top = Math.min(top, y);                            // 더 작은 쪽을 위로
            right = Math.max(right, x);                        // 더 큰 쪽을 오른쪽으로
            bottom = Math.max(bottom, y);                      // 더 큰 쪽을 아래로
        }
        return new Rectangle(left - MORE, top - MORE, right - left + MORE * 2, bottom - top + MORE * 2);
    }
}
