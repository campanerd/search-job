package br.com.searchjob.sync.meupadrinho;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Envelope of {@code GET /vagas}. Only the fields we use are read; the rest (flags,
 * paging, anything new) is ignored.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
record MeuPadrinhoListResponse(@JsonProperty("vagas") List<Item> jobs,
		@JsonProperty("itens_totais") Integer totalItems) {

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Item(@JsonProperty("nano_id") String nanoId, @JsonProperty("slug") String slug,
			@JsonProperty("titulo_vaga") String title, @JsonProperty("empresa_nome") String company,
			@JsonProperty("plataforma") String platform, @JsonProperty("nivel") String level,
			@JsonProperty("cargo") String area, @JsonProperty("forma_trabalho") String workMode,
			@JsonProperty("horario_registro") String registeredAt, @JsonProperty("vaga_encerrada") Boolean closed) {

	}

}
