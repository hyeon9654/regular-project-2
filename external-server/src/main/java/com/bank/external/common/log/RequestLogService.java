package com.bank.external.common.log;

import lombok.RequiredArgsConstructor;
import org.springframework.http.RequestEntity;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class RequestLogService {

    private final RequestLogRepository requestLogRepository;

    // 요청 로그 저장
    public void saveLog(RequestLogEntity log){
        requestLogRepository.save(log);  // 자기 트랜잭션을 따로 열고 바로 저장
    }
}
