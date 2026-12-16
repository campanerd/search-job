package br.com.searchjob.sync.apibr;

import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
 * A technology label has two ways in. If it is in the dictionary of aliases, it becomes
 * the canonical name (the job gets that technology even if the table does not have it
 * yet). If it is not, it becomes a technology only when a technology with that name
 * (ignoring case, accents, hyphens, spaces and slashes) already exists in the table, and
 * then the name is the one of the table. A technology is never created from an unknown
 * label. The labels nobody understood are returned in {@link Traits#unmapped()} so the
 * source can report which ones are missing.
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
			List<String> technologies, boolean brokenLink, List<String> unmapped) {

	}

	/** Labels that mean nothing to us; ignored without a log line. */
	private static final Set<String> IGNORED = Set.of("stale", "verificada", "formato sugerido", "alocado",
			"remoteok.io", "weworkremotely.com");

	/**
	 * Contract labels that have no value in {@link ContractType}, so they become null.
	 */
	private static final Set<String> CONTRACTS_WITHOUT_ENUM = Set.of("contrato", "freelance", "freelancer", "freela");

	/**
	 * Technologies the API BR is known to have as labels (the old survey of the
	 * {@code backend-br} repository). Only these are sent to the API as the
	 * {@code labels} filter: the new ones may not exist there with the same name, and a
	 * filter by a label that does not exist would bring nothing.
	 */
	private static final Map<String, String> FILTER_TECHNOLOGIES = technologies();

	/** Every alias that becomes a technology when it appears as a label. */
	private static final Map<String, String> TECHNOLOGIES = allTechnologies();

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
		return translate(labelNames, Map.of());
	}

	/**
	 * @param tableIndex the technologies already in the table, by {@link #comparable}
	 * (see {@link #technologyIndex}); an unknown label that matches one becomes it
	 */
	static Traits translate(List<String> labelNames, Map<String, String> tableIndex) {
		Level level = null;
		WorkMode workMode = null;
		ContractType contractType = null;
		String city = null;
		String state = null;
		boolean brokenLink = false;
		List<String> technologies = new ArrayList<>();
		List<String> unmapped = new ArrayList<>();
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
				// Same technology already in the table with another spelling: use that
				// one
				technology = tableIndex.getOrDefault(comparable(technology), technology);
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
			if (understood || CONTRACTS_WITHOUT_ENUM.contains(key)) {
				continue;
			}
			String known = tableIndex.get(comparable(key));
			if (known != null) {
				if (!technologies.contains(known)) {
					technologies.add(known);
				}
				continue;
			}
			log.debug("Ignoring unknown API BR label '{}'", key);
			if (!unmapped.contains(key)) {
				unmapped.add(key);
			}
		}
		return new Traits(level, workMode, contractType, city, state, List.copyOf(technologies), brokenLink,
				List.copyOf(unmapped));
	}

	/**
	 * Index of the technology names of the table by their comparable form; when two names
	 * have the same form, the first wins.
	 */
	static Map<String, String> technologyIndex(Collection<String> tableNames) {
		Map<String, String> index = new HashMap<>();
		if (tableNames == null) {
			return index;
		}
		for (String name : tableNames) {
			if (name != null && !name.isBlank()) {
				String key = comparable(name);
				if (!key.isEmpty()) {
					index.putIfAbsent(key, name);
				}
			}
		}
		return index;
	}

	/**
	 * Lower case, no accents, and only letters, digits, {@code +} and {@code #}: so "SQL
	 * Server", "sql-server" and "sqlserver" are the same, "CI/CD" and "ci cd" too, and
	 * "C#" is not "C". (Same idea as the freehire source; unifying the two is left for
	 * later so the sources do not depend on each other.)
	 */
	static String comparable(String value) {
		return normalize(value).replaceAll("[^a-z0-9+#]", "");
	}

	/**
	 * The canonical name, for the {@code labels} filter, of a word of a search term, or
	 * null. Only the technologies the API is known to have as labels.
	 */
	static String technologyOf(String term) {
		return FILTER_TECHNOLOGIES.get(normalize(term));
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

	/**
	 * The old aliases plus the technologies most asked for in the market. Choices:
	 * "Spring" and "Spring Boot" are two technologies (a label "Spring" is not read as
	 * Spring Boot), "React" and "React Native" are two, and "Java" is never "JavaScript".
	 * Labels that are ambiguous or too short to be sure ("C", "R", "Next", "Express",
	 * "API", "Shell") are left out on purpose.
	 */
	private static Map<String, String> allTechnologies() {
		Map<String, String> all = new HashMap<>(FILTER_TECHNOLOGIES);
		Map<String, List<String>> added = new LinkedHashMap<>();
		added.put("React", List.of("react", "reactjs", "react.js", "react js"));
		added.put("React Native", List.of("react native", "reactnative"));
		added.put("Angular", List.of("angular", "angular2", "angular 2"));
		added.put("Vue.js", List.of("vue", "vuejs", "vue.js", "vue js"));
		added.put("Next.js", List.of("next.js", "nextjs", "next js"));
		added.put("NestJS", List.of("nestjs", "nest.js", "nest js"));
		added.put("Spring", List.of("spring", "spring framework"));
		added.put("Spring Boot", List.of("spring boot", "springboot"));
		added.put("Quarkus", List.of("quarkus"));
		added.put("Micronaut", List.of("micronaut"));
		added.put("Hibernate", List.of("hibernate"));
		added.put("JPA", List.of("jpa"));
		added.put("JUnit", List.of("junit"));
		added.put("Mockito", List.of("mockito"));
		added.put("Maven", List.of("maven"));
		added.put("Gradle", List.of("gradle"));
		added.put("Java EE", List.of("java ee", "javaee", "j2ee", "jakarta ee"));
		added.put("Kotlin", List.of("kotlin"));
		added.put("Swift", List.of("swift", "swiftui"));
		added.put("Objective-C", List.of("objective c", "objectivec", "objc"));
		added.put("Android", List.of("android"));
		added.put("iOS", List.of("ios"));
		added.put("Flutter", List.of("flutter"));
		added.put("Dart", List.of("dart"));
		added.put("PHP", List.of("php"));
		added.put("Laravel", List.of("laravel"));
		added.put("Symfony", List.of("symfony"));
		added.put("WordPress", List.of("wordpress"));
		added.put("Ruby", List.of("ruby"));
		added.put("Ruby on Rails", List.of("rails", "ruby on rails", "ror"));
		added.put("C#", List.of("c#", "csharp", "c sharp"));
		added.put("C++", List.of("c++", "cpp"));
		added.put("Rust", List.of("rust"));
		added.put("Elixir", List.of("elixir"));
		added.put("Perl", List.of("perl"));
		added.put("COBOL", List.of("cobol"));
		added.put("Delphi", List.of("delphi"));
		added.put("Bash", List.of("bash"));
		added.put("Django", List.of("django"));
		added.put("Flask", List.of("flask"));
		added.put("FastAPI", List.of("fastapi", "fast api"));
		added.put("Pandas", List.of("pandas"));
		added.put("NumPy", List.of("numpy"));
		added.put("TensorFlow", List.of("tensorflow"));
		added.put("PyTorch", List.of("pytorch"));
		added.put("HTML", List.of("html", "html5"));
		added.put("CSS", List.of("css", "css3"));
		added.put("Sass", List.of("sass", "scss"));
		added.put("Tailwind CSS", List.of("tailwind", "tailwindcss", "tailwind css"));
		added.put("Bootstrap", List.of("bootstrap"));
		added.put("jQuery", List.of("jquery"));
		added.put("GraphQL", List.of("graphql"));
		added.put("REST", List.of("rest", "restful", "rest api", "api rest", "apis rest", "api restful"));
		added.put("SQL Server", List.of("sql server", "sqlserver", "mssql", "ms sql", "microsoft sql server"));
		added.put("PL/SQL", List.of("pl/sql", "plsql", "pl sql"));
		added.put("MariaDB", List.of("mariadb"));
		added.put("SQLite", List.of("sqlite"));
		added.put("Redis", List.of("redis"));
		added.put("DynamoDB", List.of("dynamodb", "dynamo db"));
		added.put("Cassandra", List.of("cassandra"));
		added.put("Elasticsearch", List.of("elasticsearch", "elastic search"));
		added.put("Kafka", List.of("kafka", "apache kafka"));
		added.put("Spark", List.of("spark", "apache spark"));
		added.put("Airflow", List.of("airflow", "apache airflow"));
		added.put("BigQuery", List.of("bigquery", "big query"));
		added.put("Snowflake", List.of("snowflake"));
		added.put("Power BI", List.of("power bi", "powerbi"));
		added.put("Tableau", List.of("tableau"));
		added.put("Jenkins", List.of("jenkins"));
		added.put("Terraform", List.of("terraform"));
		added.put("Ansible", List.of("ansible"));
		added.put("GitHub Actions", List.of("github actions"));
		added.put("GitLab CI", List.of("gitlab ci"));
		added.put("GitHub", List.of("github"));
		added.put("GitLab", List.of("gitlab"));
		added.put("Grafana", List.of("grafana"));
		added.put("Prometheus", List.of("prometheus"));
		added.put("Selenium", List.of("selenium"));
		added.put("Cypress", List.of("cypress"));
		added.put("Jest", List.of("jest"));
		added.put("Postman", List.of("postman"));
		for (Map.Entry<String, List<String>> entry : added.entrySet()) {
			for (String alias : entry.getValue()) {
				String previous = all.put(normalize(alias), entry.getKey());
				if (previous != null && !previous.equals(entry.getKey())) {
					throw new IllegalStateException("Alias '" + alias + "' points to two technologies");
				}
			}
		}
		return Map.copyOf(all);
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
