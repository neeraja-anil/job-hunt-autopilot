package com.jobhunt.resumes.controller;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * A resume upload over {@code spring.servlet.multipart.max-file-size} (10 MB) is answered with 400, as for any other
 * file the upload refuses, instead of Spring's default 413. Multipart requests are resolved lazily
 * ({@code spring.servlet.multipart.resolve-lazily}), so the limit trips while the upload's arguments are resolved,
 * with {@link ResumesController} as the handler, and this advice applies to it alone.
 */
@RestControllerAdvice(assignableTypes = ResumesController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class UploadSizeAdvice {

	@ExceptionHandler(MaxUploadSizeExceededException.class)
	ProblemDetail tooLarge(MaxUploadSizeExceededException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "The file is larger than 10 MB.");
	}

}
