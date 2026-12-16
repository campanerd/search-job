package br.com.searchjob.job;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Monta o link da vaga no site da fonte. O Meu Padrinho tem formato conhecido (montado a
 * partir do {@code externalId} e do {@code slug}). No Himalayas o endereço da vaga no
 * site deles já vem pronto e é guardado no {@code slug}. No freehire o link é montado a
 * partir do {@code slug} (o {@code public_slug} da vaga). Para as outras fontes o link do
 * site é desconhecido e o resultado é {@code null}.
 */
public final class JobLinks {

	/**
	 * Base do link de uma vaga no site do Meu Padrinho; o link completo é
	 * {@code <base><nano_id>-<slug>}, onde o {@code nano_id} é o {@code externalId} da
	 * vaga e o {@code slug} é só a parte do título.
	 */
	public static final String MEU_PADRINHO_JOB_URL = "https://meupadrinho.com.br/vaga/";

	/**
	 * Base do link de uma vaga no site do freehire; o link completo é
	 * {@code <base><slug>}, onde o {@code slug} é o {@code public_slug} da vaga.
	 */
	public static final String FREEHIRE_JOB_URL = "https://freehire.me/jobs/";

	/** Só letras, números, hífen e sublinhado: nada que mude o caminho ou a consulta. */
	private static final Pattern FREEHIRE_SLUG = Pattern.compile("[A-Za-z0-9_-]+");

	private JobLinks() {
	}

	public static String siteLink(Job job) {
		return siteLink(job.getSource(), job.getExternalId(), job.getSlug());
	}

	/**
	 * Devolve {@code null} se a fonte não tem link conhecido ou se faltam os dados da
	 * fonte: o {@code externalId} e o {@code slug} no Meu Padrinho; um {@code slug} que
	 * seja um endereço http(s) no Himalayas (o link usado exatamente como veio); só o
	 * {@code slug} no freehire, e só se ele tiver apenas letras, números, hífen e
	 * sublinhado (senão não há link).
	 */
	public static String siteLink(Source source, String externalId, String slug) {
		if (source == Source.HIMALAYAS) {
			return isWebAddress(slug) ? slug : null;
		}
		if (source == Source.FREEHIRE) {
			return (isBlank(slug) || !FREEHIRE_SLUG.matcher(slug).matches()) ? null : FREEHIRE_JOB_URL + slug;
		}
		if (source != Source.MEU_PADRINHO || isBlank(externalId) || isBlank(slug)) {
			return null;
		}
		return MEU_PADRINHO_JOB_URL + externalId + "-" + slug;
	}

	private static boolean isWebAddress(String value) {
		if (isBlank(value)) {
			return false;
		}
		String lower = value.toLowerCase(Locale.ROOT);
		return lower.startsWith("https://") || lower.startsWith("http://");
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

}
