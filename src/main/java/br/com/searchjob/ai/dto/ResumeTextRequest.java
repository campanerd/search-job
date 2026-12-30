package br.com.searchjob.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResumeTextRequest(@NotBlank @Size(max = 30000) String text) {

	// the request log (DEBUG) prints the object: never the résumé
	@Override
	public String toString() {
		return "ResumeTextRequest[text=***]";
	}

}
