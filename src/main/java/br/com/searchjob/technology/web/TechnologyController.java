package br.com.searchjob.technology.web;

import br.com.searchjob.technology.dto.TechnologyResponse;
import br.com.searchjob.technology.repository.TechnologyQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/technologies")
@RequiredArgsConstructor
@Tag(name = "Technologies", description = "Known technologies, to suggest terms when building a profile")
public class TechnologyController {

	private final TechnologyQuery query;

	@GetMapping
	@Operation(summary = "List technologies",
			description = "Technologies ordered by name (case-insensitive), optionally filtered by part of the name.")
	@ApiResponse(responseCode = "200", description = "Technologies ordered by name (empty if there is none)")
	@ApiResponse(responseCode = "400", description = "Limit outside 1 to 200")
	public List<TechnologyResponse> listTechnologies(
			@RequestParam(required = false) @Parameter(
					description = "Part of the name, case-insensitive (ASCII letters only)") String name,
			@RequestParam(defaultValue = "50") @Min(1) @Max(200) @Parameter(
					description = "Maximum number of technologies, from 1 to 200") int limit) {
		return this.query.listTechnologies(name, limit).stream().map(TechnologyResponse::from).toList();
	}

}
