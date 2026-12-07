package external.idcard;

import external.idcard.dto.VisionResponse;
import org.springframework.stereotype.Component;

import java.awt.*;

// 사진에서 주민번호 뒷자리 검게 가리는 곳
@Component
public class PhotoHider {

    private static final int MORE = 5;  // 네모 사방으로 5px 더크게 마스킹 처리하기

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
