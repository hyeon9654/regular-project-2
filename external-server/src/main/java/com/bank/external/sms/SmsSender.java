package com.bank.external.sms;

import com.bank.external.common.exception.BusinessException;
import com.solapi.sdk.SolapiClient;
import com.solapi.sdk.message.model.Message;
import com.solapi.sdk.message.service.DefaultMessageService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class SmsSender {

    private final DefaultMessageService messageService; // 솔라피 제공 : 문자를 실제로 보내주는 객체
    private final String from; // 보내는 번호

    public SmsSender(@Value("${sms.api-key}") String apiKey,
                     @Value("${sms.api-secret}") String apiSecret,
                     @Value("${sms.from}") String from){
        this.messageService = SolapiClient.INSTANCE.createInstance(apiKey,apiSecret); // 솔라피 제공 : 키로 발송 객체 만들기
        this.from = from;
    }

    public void send(String to, String text){
        Message message = new Message(); // 솔라피 제공 : 보낼 문자 한통
        message.setFrom(from);  // 보낼 번호
        message.setTo(to);      // 받는 번호
        message.setText(text);  // 문자 내용

        try {
            messageService.send(message);   // 솔라피 서버로 발송 요청
        } catch (Exception e){
            log.error("문자 발송 실패", e);   // 발송 실패 로그
            throw new BusinessException(SmsErrorCode.SEND_FAILED); // 앱에는 502
        }
    }
}
