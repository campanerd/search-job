package br.com.searchjob.sync.meupadrinho;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Answers of {@code GET /vagas/{nano_id}} and {@code GET /vagas/{nano_id}/tecnologias}.
 * Only the fields we use are declared, so nothing else is ever read: in particular the
 * recruiter and the contact e-mail (personal data, never stored), and the salary (its
 * format is not known, so it stays null).
 */
final class MeuPadrinhoDetailResponse {

	private MeuPadrinhoDetailResponse() {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Detail(@JsonProperty("descricao_vaga") String description, @JsonProperty("link_vaga") String link,
			@JsonProperty("local") String place, @JsonProperty("tipo_contrato") String contractType,
			@JsonProperty("vaga_encerrada") Boolean closed) {

	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Technologies(@JsonProperty("tecnologias_vaga") List<String> technologies) {

	}

}
