package br.com.searchjob.job;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;

/**
 * Monta o link da vaga no site da fonte. Só o Meu Padrinho tem esse formato conhecido;
 * para as outras fontes o link do site é desconhecido e o resultado é {@code null}.
 */
public final class JobLinks {

	/**
	 * Base do link de uma vaga no site do Meu Padrinho; o link completo é
	 * {@code <base><nano_id>-<slug>}, onde o {@code nano_id} é o {@code externalId} da
	 * vaga e o {@code slug} é só a parte do título.
	 */
	public static final String MEU_PADRINHO_JOB_URL = "https://meupadrinho.com.br/vaga/";

	private JobLinks() {
	}

	public static String siteLink(Job job) {
		return siteLink(job.getSource(), job.getExternalId(), job.getSlug());
	}

	/**
	 * Devolve {@code null} se a fonte não tem link conhecido ou se faltam o
	 * {@code externalId} ou o {@code slug}.
	 */
	public static String siteLink(Source source, String externalId, String slug) {
		if (source != Source.MEU_PADRINHO || isBlank(externalId) || isBlank(slug)) {
			return null;
		}
		return MEU_PADRINHO_JOB_URL + externalId + "-" + slug;
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

}
