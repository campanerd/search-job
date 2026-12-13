package br.com.searchjob.profile.dto;

import br.com.searchjob.job.dto.JobResponse;

import java.util.List;

/**
 * Uma vaga que combina com o perfil. {@code score} é a soma dos pesos das tecnologias
 * PREFERRED que a vaga tem; {@code technologiesKnown} é {@code false} quando a vaga ainda
 * não tem nenhuma tecnologia no banco (então não somou nada nem foi eliminada por
 * REQUIRED); {@code unknownFields} lista os filtros do perfil que não foram conferidos
 * porque a vaga não tem o dado (level, area, workMode, contractType, city, state,
 * salary); {@code duplicates} e {@code duplicateJobIds} são as outras vagas com o mesmo
 * título e empresa, agrupadas neste item.
 */
// @formatter:off
public record ProfileJobMatchResponse(

		JobResponse job,
		String siteLink,
		int score,
		boolean technologiesKnown,
		List<String> matchedPreferred,
		List<String> matchedRequired,
		List<String> unknownFields,
		int duplicates,
		List<Long> duplicateJobIds

) {

}
// @formatter:on
