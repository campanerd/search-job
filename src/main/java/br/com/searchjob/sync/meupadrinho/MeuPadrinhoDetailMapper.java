package br.com.searchjob.sync.meupadrinho;

import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.sync.JobDetails;

import java.net.URI;
import java.net.URISyntaxException;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Turns the detail of Meu Padrinho into {@link JobDetails}. It never guesses: a place
 * that is not "City, UF" with a real Brazilian state, a contract type that is not CLT or
 * PJ and a link that is not http(s) stay null. The salary is not read at all.
 */
final class MeuPadrinhoDetailMapper {

	/** Longest description kept (the column is TEXT, but a limit guards the database). */
	static final int MAX_DESCRIPTION = 50_000;

	/** Size of the {@code job.url} and {@code job.city} columns. */
	private static final int MAX_URL = 1000;

	private static final int MAX_CITY = 100;

	/** More technologies than this in one job is not a real list. */
	private static final int MAX_TECHNOLOGIES = 100;

	private static final Set<String> STATES = Set.of("AC", "AL", "AP", "AM", "BA", "CE", "DF", "ES", "GO", "MA", "MT",
			"MS", "MG", "PA", "PB", "PR", "PE", "PI", "RJ", "RN", "RS", "RO", "RR", "SC", "SP", "SE", "TO");

	private MeuPadrinhoDetailMapper() {
	}

	static JobDetails toDetails(MeuPadrinhoDetailResponse.Detail detail, List<String> technologies) {
		String[] place = toPlace(detail.place());
		return new JobDetails(toDescription(detail.description()), toLink(detail.link()), place[0], place[1],
				toContractType(detail.contractType()), cleanTechnologies(technologies));
	}

	static String toDescription(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		String text = value.strip();
		return (text.length() > MAX_DESCRIPTION) ? text.substring(0, MAX_DESCRIPTION) : text;
	}

	/** Only an absolute http or https address, as the source wrote it. */
	static String toLink(String value) {
		if (value == null || value.isBlank() || value.strip().length() > MAX_URL) {
			return null;
		}
		String link = value.strip();
		try {
			URI uri = new URI(link);
			String scheme = (uri.getScheme() != null) ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
			boolean web = scheme.equals("http") || scheme.equals("https");
			return (web && uri.getHost() != null) ? link : null;
		}
		catch (URISyntaxException ex) {
			return null;
		}
	}

	/**
	 * {@code "Santa Luzia, MG"} gives {city, state}; anything else gives {null, null}.
	 */
	static String[] toPlace(String value) {
		String[] none = { null, null };
		if (value == null) {
			return none;
		}
		int comma = value.lastIndexOf(',');
		if (comma < 1) {
			return none;
		}
		String city = value.substring(0, comma).strip();
		String state = value.substring(comma + 1).strip().toUpperCase(Locale.ROOT);
		if (city.isEmpty() || city.length() > MAX_CITY || !STATES.contains(state)) {
			return none;
		}
		return new String[] { city, state };
	}

	static ContractType toContractType(String value) {
		if (value == null) {
			return null;
		}
		String normalized = Normalizer.normalize(value.strip(), Normalizer.Form.NFD)
			.replaceAll("\\p{M}", "")
			.toLowerCase(Locale.ROOT);
		return switch (normalized) {
			case "clt" -> ContractType.CLT;
			case "pj" -> ContractType.PJ;
			default -> null;
		};
	}

	private static List<String> cleanTechnologies(List<String> technologies) {
		if (technologies == null) {
			return List.of();
		}
		return technologies.stream()
			.filter((name) -> name != null && !name.isBlank())
			.map(String::strip)
			.limit(MAX_TECHNOLOGIES)
			.toList();
	}

}
