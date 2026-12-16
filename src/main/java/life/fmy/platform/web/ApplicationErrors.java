package life.fmy.platform.web;

import life.fmy.shared.ApplicationError;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
class ApplicationErrors {
  @ExceptionHandler(ApplicationError.class)
  ResponseEntity<ProblemDetail> handle(ApplicationError e) {
    HttpStatus status =
        switch (e.kind()) {
          case INVALID -> HttpStatus.BAD_REQUEST;
          case CONFLICT -> HttpStatus.CONFLICT;
          case MISSING -> HttpStatus.NOT_FOUND;
        };
    return ResponseEntity.status(status)
        .body(ProblemDetail.forStatusAndDetail(status, e.getMessage()));
  }
}
