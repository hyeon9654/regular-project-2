package internal.queue;

import internal.common.exception.BusinessException;
import internal.common.exception.CommonErrorCode;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

// 큐 본문 JSON 글자 <-> 자바 객체 바꾸기 (처리기들이 같이 씀)
@Component
@RequiredArgsConstructor
public class QueueJson {

    private final JsonMapper jsonMapper;                    // JSON 글자와 객체를 바꿔 줌
    private final Validator validator;                      // DTO의 @NotBlank 같은 검사를 실행해 줌

    // JSON 글자 -> 객체로 풀고 칸 검사까지 (틀리면 400)
    public <T> T read(String body, Class<T> type) {
        T value;
        if (body == null) {                                         // 본문 칸이 아예 없으면
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        try {
            value = jsonMapper.readValue(body, type);       // 글자를 type 모양 객체로 풂
        } catch (JacksonException e) {                      // JSON 모양이 깨졌거나 칸 타입이 다름
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        if (value == null || !validator.validate(value).isEmpty()) {   // 본문이 비었거나 검사에 걸린 칸이 있으면
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return value;
    }

    // 객체 -> JSON 글자로 (답 본문 만들 때)
    public String write(Object value) {
        return jsonMapper.writeValueAsString(value);        // 객체를 JSON 글자로 바꿈
    }
}