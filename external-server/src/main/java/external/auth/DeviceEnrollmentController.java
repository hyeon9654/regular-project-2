package external.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth/customer/device-enrollment")
@RequiredArgsConstructor
class DeviceEnrollmentController {
    private static final String PHONE = "01[016789][0-9]{7,8}";
    private static final String UUID_V4 = "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}";
    private static final String SIX_DIGITS = "[0-9]{6}";
    private final DeviceEnrollmentService enrollment;

    @PostMapping("/start")
    @ResponseStatus(HttpStatus.ACCEPTED)
    StartResponse start(@Valid @RequestBody StartRequest request, HttpServletRequest http) {
        return new StartResponse(enrollment.start(request.phone(), request.deviceUuid(), http.getRemoteAddr()));
    }

    @PostMapping("/complete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void complete(@Valid @RequestBody CompleteRequest request, HttpServletRequest http) {
        enrollment.complete(request.phone(), request.deviceUuid(), request.challengeId(),
                request.code(), request.pin(), http.getRemoteAddr());
    }

    record StartRequest(@NotBlank @Pattern(regexp = PHONE) String phone,
                        @NotBlank @Pattern(regexp = UUID_V4) String deviceUuid) {}
    record StartResponse(String challengeId) {}
    record CompleteRequest(@NotBlank @Pattern(regexp = PHONE) String phone,
                           @NotBlank @Pattern(regexp = UUID_V4) String deviceUuid,
                           @NotBlank @Pattern(regexp = UUID_V4) String challengeId,
                           @NotBlank @Pattern(regexp = SIX_DIGITS) String code,
                           @NotBlank @Pattern(regexp = SIX_DIGITS) String pin) {}
}
