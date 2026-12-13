package br.com.searchjob.job.dto;

import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;

/**
 * Filtros da lista de vagas. Campo {@code null} (ou {@code title} em branco) é ignorado;
 * {@code active} é obrigatório: {@code true} só ativas, {@code false} só encerradas.
 * {@code title} é um pedaço do título, sem diferenciar maiúsculas de minúsculas.
 */
// @formatter:off
public record JobListFilter(

		Level level,
		Area area,
		WorkMode workMode,
		ContractType contractType,
		String title,
		boolean active

) {

}
// @formatter:on
