package br.com.searchjob.ai.web;

import br.com.searchjob.ai.client.AiException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns the failures of the AI APIs into a {@code ProblemDetail} (status, title and a
 * {@code detail} written in Portuguese for the end user). Only the controllers of this
 * package are covered: the other APIs keep their own error format.
 */
@RestControllerAdvice(basePackages = "br.com.searchjob.ai.web")
public class AiExceptionHandler {

	@ExceptionHandler(AiException.class)
	public ProblemDetail handle(AiException exception) {
		HttpStatus status = exception.getStatus();
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, exception.getMessage());
		problem.setTitle(status.getReasonPhrase());
		return problem;
	}

}
