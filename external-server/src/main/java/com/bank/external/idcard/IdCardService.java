package com.bank.external.idcard;

import com.bank.external.common.exception.BusinessException;
import com.bank.external.idcard.dto.IdCardReadResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Set;

// 신분증 확인 순서를 정하는 곳
@Service
@RequiredArgsConstructor
class IdCardService {

    private static final Set<String> IMAGE_TYPES = Set.of("image/jpeg", "image/png");  // 받는 사진 종류

    private final VisionReader visionReader;                       // 구글에 글자 읽기 부탁
    private final IdCardParser idCardParser;                       // 글자 → 이름·생년월일
    private final IdCardStore idCardStore;                         // Redis 10분 보관

    // 신분증 읽기 (사진 → 읽은 값 보관 → 화면용 응답)
    IdCardReadResponse readCard(Long memberId, IdType idType, MultipartFile image) {
        // MultipartFile : 파일 업로드 요청(multipart/form-data)으로 온 파일을 담고, 이름표(getContentType)와 내용(getBytes)을 꺼낼 수 있다.
        byte[] imageBytes = getBytes(image);                       // 1. 사진 확인하고 바이트로
        String text = visionReader.readText(imageBytes);           // 2. 구글이 읽은 전체 글자
        IdCardInfo info = idCardParser.read(text, idType)          // 3. 이름·생년월일 뽑기
                .orElseThrow(() -> new BusinessException(IdCardErrorCode.TEXT_NOT_FOUND));  // 못 찾으면 422
        idCardStore.saveRead(memberId, info);                      // 4. 10분 보관 ("맞아요" 때 꺼냄)
        return IdCardReadResponse.from(info);                      // 5. 이름·생년월일·발급일자만 응답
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