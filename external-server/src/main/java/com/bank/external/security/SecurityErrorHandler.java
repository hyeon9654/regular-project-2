package com.bank.external.security;

import com.bank.external.common.exception.CommonErrorCode;
import com.bank.external.common.exception.ErrorCode;
import com.bank.external.common.exception.ErrorResponse;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Component
@RequiredArgsConstructor
public class SecurityErrorHandler implements AuthenticationEntryPoint, AccessDeniedHandler {
    // AuthenticationEntryPoint : 로그인 안된 요청 처리 , AccessDeniedHandler : 권한 없는 요청 처리

    private final JsonMapper jsonMapper; // 자바 객체 JSON으로 바꾸기

    // 401일 때 스프링이 부름
    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException authException) throws IOException, ServletException {
        write(response, CommonErrorCode.UNAUTHORIZED);
    }

    // 403일 때 스프링이 부름
    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException accessDeniedException) throws IOException, ServletException {
        write(response, CommonErrorCode.FORBIDDEN);
    }

    private void write(HttpServletResponse response, ErrorCode errorCode) throws IOException{
        response.setStatus(errorCode.getStatus().value());      // 상태코드 (401, 403)
        response.setContentType(MediaType.APPLICATION_JSON_VALUE); // 본문 JSON
        response.setCharacterEncoding(StandardCharsets.UTF_8.name()); // 한글 안깨지게
        response.getWriter().write(jsonMapper.                  // {code, message}를 써서 보낸다
                writeValueAsString(new ErrorResponse(errorCode.name(), errorCode.getMessage())));
    }
}
