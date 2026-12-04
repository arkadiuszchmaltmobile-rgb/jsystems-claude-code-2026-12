package com.hwservice.copilot.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;

/** Maps errors to RFC 9457 problem+json with Polish {@code detail}; no stack traces or internals (ADR-001 §5). */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    static ProblemDetail problem(int status, String detail, List<ApiProblem.FieldError> errors) {
        var p = ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(status), detail);
        if (errors != null && !errors.isEmpty()) {
            p.setProperty("errors", errors);
        }
        return p;
    }

    @ExceptionHandler(ApiProblem.class)
    ProblemDetail api(ApiProblem e) {
        return problem(e.status(), e.getMessage(), e.errors());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ProblemDetail tooLarge(MaxUploadSizeExceededException e) {
        return problem(413, "Plik przekracza limit 10 MB", List.of(new ApiProblem.FieldError("image", "Plik przekracza limit 10 MB")));
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    ProblemDetail missingPart(MissingServletRequestPartException e) {
        if ("image".equals(e.getRequestPartName())) {
            return problem(400, "Dodaj zdjęcie urządzenia",
                    List.of(new ApiProblem.FieldError("image", "Dodaj zdjęcie urządzenia")));
        }
        return problem(400, "Brak danych formularza", List.of());
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class})
    ProblemDetail badRequest(Exception e) {
        return problem(400, "Nieprawidłowe dane żądania", List.of());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ProblemDetail notFound(NoResourceFoundException e) {
        return problem(404, "Nie znaleziono zasobu", List.of());
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception e) {
        log.error("Unhandled error", e);
        return problem(500, "Wystąpił nieoczekiwany błąd serwera. Spróbuj ponownie.", List.of());
    }
}
