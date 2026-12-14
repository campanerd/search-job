package br.com.searchjob.sync.apibr;

import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the labels of an API BR issue into the fields of a job. The labels are free text
 * written by many repositories, so the table of aliases below ignores case, accents,
 * emoji and punctuation ("Sênior", "Senior", "Level-sênior" and "👴 Senior" are the
 * same). A label that is not in the table is ignored, never an error.
 * <p>
 * When an issue has more than one label for the same field (for example "Júnior" and
 * "Pleno"), the first one wins.
 */
final class ApiBrLabelTranslator {

	private static final Logger log = LoggerFactory.getLogger(ApiBrLabelTranslator.class);

	/**
	 * What the labels of one issue say. Fields they do not mention stay null or empty.
	 */
	record Traits(Level level, WorkMode workMode, ContractType contractType, String city, String state,
			List<String> technologies, boolean brokenLink) {

	}

	/** Labels that mean nothing to us; ignored without a log line. */
	private static final Set<String> IGNORED = Set.of("stale", "verificada", "formato sugerido", "alocado",
			"remoteok.io", "weworkremotely.com");

	/**
	 * Contract labels that have no value in {@link ContractType}, so they become null.
	 */
	private static final Set<String> CONTRACTS_WITHOUT_ENUM = Set.of("contrato", "freelance", "freelancer", "freela");

	private static final Map<String, String> TECHNOLOGIES = technologies();

	private static final Set<String> STATES = Set.of("AC", "AL", "AP", "AM", "BA", "CE", "DF", "ES", "GO", "MA", "MT",
			"MS", "MG", "PA", "PB", "PR", "PE", "PI", "RJ", "RN", "RS", "RO", "RR", "SC", "SP", "SE", "TO");

	/**
	 * "Presencial - Goiânia/GO" and the same for hybrid: the place after the work mode.
	 */
	private static final Pattern PLACE = Pattern.compile("^(?:presencial|h\\p{L}brid[oa])\\s*[-–:]\\s*(.+)$",
			Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

	private static final Pattern CITY_AND_STATE = Pattern.compile("^(\\p{L}[\\p{L}\\s.'’]*?)\\s*[/,-]\\s*(\\p{L}{2})$");

	private static final Pattern ONLY_STATE = Pattern.compile("^\\p{L}{2}$");

	private ApiBrLabelTranslator() {
	}

	static Traits translate(List<String> labelNames) {
		Level level = null;
		WorkMode workMode = null;
		ContractType contractType = null;
		String city = null;
		String state = null;
		boolean brokenLink = false;
		List<String> technologies = new ArrayList<>();
		for (String name : labelNames) {
			String key = normalize(name);
			if (key.isEmpty() || IGNORED.contains(key)) {
				continue;
			}
			if (key.equals("link quebrado")) {
				brokenLink = true;
				continue;
			}
			String technology = TECHNOLOGIES.get(key);
			if (technology != null) {
				if (!technologies.contains(technology)) {
					technologies.add(technology);
				}
				continue;
			}
			boolean understood = false;
			Level foundLevel = toLevel(key);
			if (foundLevel != null) {
				understood = true;
				level = (level == null) ? foundLevel : level;
			}
			WorkMode foundMode = toWorkMode(key);
			if (foundMode != null) {
				understood = true;
				if (workMode == null) {
					workMode = foundMode;
					String[] place = placeOf(name, foundMode);
					city = place[0];
					state = place[1];
				}
			}
			ContractType foundContract = toContractType(key);
			if (foundContract != null) {
				understood = true;
				contractType = (contractType == null) ? foundContract : contractType;
			}
			if (!understood && !CONTRACTS_WITHOUT_ENUM.contains(key)) {
				log.debug("Ignoring unknown API BR label '{}'", key);
			}
		}
		return new Traits(level, workMode, contractType, city, state, List.copyOf(technologies), brokenLink);
	}

	/** The canonical technology name for a word of a search term, or null. */
	static String technologyOf(String term) {
		return TECHNOLOGIES.get(normalize(term));
	}

	static Level toLevel(String key) {
		for (String token : key.split("[ /]+")) {
			Level level = switch (token) {
				case "estagio", "estagiario", "intern" -> Level.INTERN;
				case "junior", "jr" -> Level.JUNIOR;
				case "pleno", "mid" -> Level.MID;
				case "senior", "sr" -> Level.SENIOR;
				case "especialista" -> Level.SPECIALIST;
				default -> null;
			};
			if (level != null) {
				return level;
			}
		}
		return null;
	}

	static WorkMode toWorkMode(String key) {
		String text = key.replace("home office", "remoto").replace("homeoffice", "remoto");
		for (String token : text.split("[ /]+")) {
			WorkMode mode = switch (token) {
				case "remoto", "remota", "remote" -> WorkMode.REMOTE;
				case "hibrido", "hibrida", "hybrid" -> WorkMode.HYBRID;
				case "presencial", "onsite" -> WorkMode.ONSITE;
				default -> null;
			};
			if (mode != null) {
				return mode;
			}
		}
		return null;
	}

	static ContractType toContractType(String key) {
		for (String token : key.split("[ /]+")) {
			switch (token) {
				case "clt":
					return ContractType.CLT;
				case "pj":
					return ContractType.PJ;
				default:
					break;
			}
		}
		return null;
	}

	/**
	 * City and state written after the work mode ("Presencial - Goiânia/GO"). Only taken
	 * when the state is a real Brazilian state, so free text such as "Presencial - 3
	 * dias" is never read as a place. Returns {city, state}, both possibly null.
	 */
	private static String[] placeOf(String originalName, WorkMode mode) {
		String[] none = new String[2];
		if (mode == WorkMode.REMOTE) {
			return none;
		}
		Matcher place = PLACE.matcher(clean(originalName));
		if (!place.matches()) {
			return none;
		}
		String rest = place.group(1).trim();
		Matcher cityAndState = CITY_AND_STATE.matcher(rest);
		if (cityAndState.matches()) {
			String state = cityAndState.group(2).toUpperCase(Locale.ROOT);
			String city = cityAndState.group(1).trim();
			if (STATES.contains(state) && city.length() <= 100) {
				return new String[] { city, state };
			}
			return none;
		}
		if (ONLY_STATE.matcher(rest).matches() && STATES.contains(rest.toUpperCase(Locale.ROOT))) {
			return new String[] { null, rest.toUpperCase(Locale.ROOT) };
		}
		return none;
	}

	/** Keeps letters (with accents), digits, spaces and a few punctuation marks. */
	private static String clean(String value) {
		if (value == null) {
			return "";
		}
		return Normalizer.normalize(value, Normalizer.Form.NFC)
			.replaceAll("[^\\p{L}\\p{N}\\s.+#/\\-–:,()%&'’]", " ")
			.replaceAll("\\s+", " ")
			.trim();
	}

	/**
	 * Lower case, no accents, no emoji; anything that is not a letter, digit, dot, plus,
	 * hash or slash becomes a space ("Node.js", ".NET", "C#" and "CI/CD" keep their
	 * form).
	 */
	static String normalize(String value) {
		if (value == null) {
			return "";
		}
		return Normalizer.normalize(value, Normalizer.Form.NFD)
			.replaceAll("\\p{M}", "")
			.toLowerCase(Locale.ROOT)
			.replaceAll("[^a-z0-9.+#/]", " ")
			.replaceAll("\\s+", " ")
			.trim();
	}

	private static Map<String, String> technologies() {
		return Map.ofEntries(Map.entry("python", "Python"), Map.entry("java", "Java"), Map.entry("node", "Node.js"),
				Map.entry("nodejs", "Node.js"), Map.entry("node.js", "Node.js"), Map.entry("javascript", "JavaScript"),
				Map.entry("js", "JavaScript"), Map.entry("typescript", "TypeScript"), Map.entry("ts", "TypeScript"),
				Map.entry("go", "Go"), Map.entry("golang", "Go"), Map.entry("scala", "Scala"),
				Map.entry(".net", ".NET"), Map.entry("dotnet", ".NET"), Map.entry("dot net", ".NET"),
				Map.entry("asp", "ASP"), Map.entry("asp.net", "ASP"), Map.entry("sql", "SQL"),
				Map.entry("postgresql", "PostgreSQL"), Map.entry("postgres", "PostgreSQL"), Map.entry("mysql", "MySQL"),
				Map.entry("mongodb", "MongoDB"), Map.entry("mongo", "MongoDB"), Map.entry("oracle", "Oracle"),
				Map.entry("aws", "AWS"), Map.entry("gcp", "GCP"), Map.entry("azure", "Azure"),
				Map.entry("docker", "Docker"), Map.entry("kubernetes", "Kubernetes"), Map.entry("k8s", "Kubernetes"),
				Map.entry("linux", "Linux"), Map.entry("windows", "Windows"), Map.entry("git", "Git"),
				Map.entry("rabbitmq", "RabbitMQ"), Map.entry("ci/cd", "CI/CD"), Map.entry("cicd", "CI/CD"),
				Map.entry("ci cd", "CI/CD"), Map.entry("testes automatizados", "Testes Automatizados"),
				Map.entry("teste automatizado", "Testes Automatizados"), Map.entry("solid", "SOLID"),
				Map.entry("ddd", "DDD"), Map.entry("microservices", "Microservices"),
				Map.entry("microservicos", "Microservices"), Map.entry("microsservicos", "Microservices"),
				Map.entry("micro services", "Microservices"), Map.entry("clean architecture", "Clean Architecture"),
				Map.entry("arquitetura limpa", "Clean Architecture"));
	}

}
