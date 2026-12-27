package credit.common.exception;

/** Same public envelope as Fink's external.common.exception.ErrorResponse. */
public record ErrorResponse(String code, String message) { }
