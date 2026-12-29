package br.com.searchjob.ai.web;

import br.com.searchjob.ai.client.AiException;
import br.com.searchjob.ai.dto.ResumeSuggestionResponse;
import br.com.searchjob.ai.dto.ResumeTextRequest;
import br.com.searchjob.ai.service.ResumeSuggestionService;
import br.com.searchjob.auth.web.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

@RestController
@RequestMapping("/users/me/resume/suggest")
@RequiredArgsConstructor
@Tag(name = "AI")
@ApiResponse(responseCode = "200", description = "Suggestions (a field is null when the résumé does not say)")
@ApiResponse(responseCode = "400", description = "Empty text or file, text too long, or the file is not a PDF")
@ApiResponse(responseCode = "413", description = "File larger than 5 MB")
@ApiResponse(responseCode = "422",
		description = "PDF without text (scanned), with a password, with more than 10 pages or damaged, or too little text")
@ApiResponse(responseCode = "429",
		description = "Daily limit of AI requests reached (of the app, or of a user with the USER role), or "
				+ "the provider refused for too many requests")
@ApiResponse(responseCode = "502", description = "The provider failed or answered something unusable")
@ApiResponse(responseCode = "503",
		description = "The AI is off (no AI_API_KEY or ai.enabled=false), or too many files being read at once")
public class ResumeSuggestionController {

	private static final String SUMMARY = "Suggest profile from resume";

	private static final String DESCRIPTION = "Reads a résumé, sent as a PDF (multipart, field \"file\") or as text "
			+ "(JSON), and suggests level, area, work mode, contract type, technologies and a short summary. "
			+ "Nothing is saved: the file is read in memory and dropped. E-mails, phones, links and document numbers "
			+ "are taken out before the text goes to the model. Error messages are in Portuguese, in the detail "
			+ "field.";

	private final ResumeSuggestionService service;

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
	@Operation(summary = SUMMARY, description = DESCRIPTION)
	public ResumeSuggestionResponse suggestFromText(@AuthenticationPrincipal Jwt jwt,
			@RequestBody @Valid ResumeTextRequest request) {
		return this.service.suggestFromText(CurrentUser.id(jwt), request.text());
	}

	@PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@Operation(summary = SUMMARY, description = DESCRIPTION)
	public ResumeSuggestionResponse suggestFromPdf(@AuthenticationPrincipal Jwt jwt,
			@RequestPart("file") MultipartFile file) {
		byte[] pdf;
		try {
			pdf = file.getBytes();
		}
		catch (IOException ex) {
			throw AiException.badRequest("Não consegui receber o arquivo. Envie de novo.");
		}
		return this.service.suggestFromPdf(CurrentUser.id(jwt), pdf);
	}

}
