package br.com.searchjob.sync.freehire;

import br.com.searchjob.common.text.NameMatcher;
import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns one job of the freehire answer into a {@link Job}. It reads a JSON tree instead
 * of a fixed class, so a missing, extra or oddly typed field never breaks the item; a
 * field that cannot be read becomes null. Salary stays null (it comes with a currency
 * that the table does not keep). The description is saved as it came (HTML). Nothing
 * about the person who posted the job is read, and the link of the job on the freehire
 * site is not stored: it is built from the {@code slug} (see {@code JobLinks}).
 * <p>
 * The {@code skills} (slugs such as {@code sql-server}) are not part of the {@link Job}:
 * {@link #skills} reads them and {@link #knownTechnologies} keeps only the ones that
 * already exist in the technology table.
 */
final class FreehireJobMapper {

	/** Size of {@code job.external_id}. */
	static final int MAX_EXTERNAL_ID = 50;

	private static final int MAX_TITLE = 255;

	private static final int MAX_COMPANY = 255;

	private static final int MAX_SLUG = 255;

	private static final int MAX_PLATFORM = 50;

	private static final int MAX_CITY = 100;

	private static final int MAX_URL = 1000;

	private static final String DEFAULT_PLATFORM = "freehire";

	private final Clock clock;

	FreehireJobMapper(Clock clock) {
		this.clock = clock;
	}

	/** Returns null when the item has no {@code public_slug} or no title. */
	Job toJob(JsonNode item) {
		if (item == null || !item.isObject()) {
			return null;
		}
		String publicSlug = text(item, "public_slug");
		String title = text(item, "title");
		if (publicSlug == null || title == null) {
			return null;
		}
		String platform = text(item, "source");
		return Job.builder()
			.source(Source.FREEHIRE)
			.externalId(externalId(publicSlug))
			.slug((publicSlug.length() <= MAX_SLUG) ? publicSlug : null)
			.title(limit(title, MAX_TITLE))
			.company(limit(text(item, "company"), MAX_COMPANY))
			.platform((platform != null) ? limit(platform, MAX_PLATFORM) : DEFAULT_PLATFORM)
			.url(applicationLink(text(item, "apply_url")))
			.description(text(item, "description"))
			.level(toLevel(item))
			.area(toArea(text(item, "category")))
			.workMode(toWorkMode(text(item, "work_mode")))
			.contractType(toContractType(item.get("engagement")))
			.city(limit(firstText(item.get("cities")), MAX_CITY))
			.publishedAt(toLocalDateTime(toInstant(text(item, "posted_at"))))
			.active(!isClosed(item))
			.syncedAt(LocalDateTime.now(this.clock))
			.build();
	}

	/**
	 * Closed only when {@code closed_at} is a text that is not blank (a date). Null,
	 * blank or any other type ({@code false}, {@code 0}, an object) means the job is
	 * open.
	 */
	private static boolean isClosed(JsonNode item) {
		JsonNode closedAt = item.get("closed_at");
		return closedAt != null && closedAt.isString() && !closedAt.asString().isBlank();
	}

	/**
	 * The {@code public_slug} as it is when it fits in 50 characters; otherwise
	 * {@code sha:} followed by 40 hexadecimal characters of its SHA-256 (160 bits, so a
	 * collision is not a real risk, and the same slug always gives the same value). The
	 * same rule as the Himalayas source, repeated here on purpose so the two packages do
	 * not depend on each other.
	 */
	static String externalId(String publicSlug) {
		if (publicSlug.length() <= MAX_EXTERNAL_ID) {
			return publicSlug;
		}
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(publicSlug.getBytes(StandardCharsets.UTF_8));
			return "sha:" + HexFormat.of().formatHex(digest, 0, 20);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is always available", ex);
		}
	}

	/**
	 * The application link as it came, but only if it is a web address that fits in the
	 * column (a link is never cut, and something that is not http(s) is never kept).
	 */
	private static String applicationLink(String link) {
		if (link == null || link.length() > MAX_URL) {
			return null;
		}
		String lower = link.toLowerCase(Locale.ROOT);
		return (lower.startsWith("https://") || lower.startsWith("http://")) ? link : null;
	}

	/**
	 * {@code experience_level}, or {@code enrichment.seniority} when the first has no
	 * value we know. See {@link #levelOf}.
	 */
	private static Level toLevel(JsonNode item) {
		Level level = levelOf(text(item, "experience_level"));
		if (level != null) {
			return level;
		}
		JsonNode enrichment = item.get("enrichment");
		return (enrichment != null && enrichment.isObject()) ? levelOf(text(enrichment, "seniority")) : null;
	}

	/**
	 * The values the API accepts in {@code seniority} are intern, junior, middle, senior,
	 * lead, staff and principal. Our levels without an exact value are SPECIALIST (read
	 * as principal) and COORDINATOR (read as lead, so it is the same as TECH_LEAD; see
	 * {@link FreehireJobSource#normalize}). Anything else gives null.
	 */
	static Level levelOf(String value) {
		if (value == null) {
			return null;
		}
		return switch (compact(value)) {
			case "intern", "internship", "trainee" -> Level.INTERN;
			case "junior", "jr" -> Level.JUNIOR;
			case "middle", "mid", "midlevel" -> Level.MID;
			case "senior", "sr" -> Level.SENIOR;
			case "lead", "techlead" -> Level.TECH_LEAD;
			case "staff" -> Level.STAFF;
			case "principal" -> Level.SPECIALIST;
			default -> null;
		};
	}

	/**
	 * Category of the job. Only the values that have an area of ours: a generic category
	 * such as {@code software_engineering} gives null.
	 */
	static Area toArea(String category) {
		if (category == null) {
			return null;
		}
		return switch (compact(category)) {
			case "backend" -> Area.BACKEND;
			case "frontend" -> Area.FRONTEND;
			case "fullstack" -> Area.FULLSTACK;
			case "mobile" -> Area.MOBILE;
			case "devops" -> Area.DEVOPS;
			case "qa" -> Area.QA;
			case "security" -> Area.SECURITY;
			case "dataengineering", "data", "datascience", "dataanalytics" -> Area.DATA;
			case "ai", "machinelearning" -> Area.AI;
			case "product", "productmanagement" -> Area.PRODUCT;
			case "customersuccess", "customersupport" -> Area.CX;
			default -> null;
		};
	}

	static WorkMode toWorkMode(String value) {
		if (value == null) {
			return null;
		}
		return switch (compact(value)) {
			case "remote" -> WorkMode.REMOTE;
			case "hybrid" -> WorkMode.HYBRID;
			case "onsite" -> WorkMode.ONSITE;
			default -> null;
		};
	}

	/** {@code engagement} is a list; the first value that is clt or pj wins. */
	static ContractType toContractType(JsonNode engagement) {
		for (String value : texts(engagement)) {
			String compact = compact(value);
			if (compact.equals("clt")) {
				return ContractType.CLT;
			}
			if (compact.equals("pj")) {
				return ContractType.PJ;
			}
		}
		return null;
	}

	/**
	 * ISO-8601 with an offset ({@code 2026-12-01T10:30:00Z}) or without one (taken as
	 * UTC). Anything else gives null.
	 */
	static Instant toInstant(String value) {
		if (value == null) {
			return null;
		}
		try {
			return OffsetDateTime.parse(value, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant();
		}
		catch (DateTimeParseException ex) {
			// next format
		}
		try {
			return LocalDateTime.parse(value, DateTimeFormatter.ISO_LOCAL_DATE_TIME).toInstant(ZoneOffset.UTC);
		}
		catch (DateTimeParseException ex) {
			return null;
		}
	}

	/** In the zone of the clock, like {@code syncedAt}. */
	private LocalDateTime toLocalDateTime(Instant instant) {
		return (instant == null) ? null : LocalDateTime.ofInstant(instant, this.clock.getZone());
	}

	// ---- technologies

	/** The raw {@code skills} of the item (slugs), without blanks. */
	static List<String> skills(JsonNode item) {
		return (item == null) ? List.of() : texts(item.get("skills"));
	}

	/**
	 * Index of the technology names of the table by their comparable form (see
	 * {@link #comparable}); when two names have the same form, the first wins.
	 */
	static Map<String, String> technologyIndex(Collection<String> tableNames) {
		Map<String, String> index = new HashMap<>();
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
	 * The names (as they are in the table) of the technologies the skills point to. A
	 * skill with no technology in the table is dropped: nothing is ever created from a
	 * slug.
	 */
	static List<String> knownTechnologies(List<String> skills, Map<String, String> index) {
		Map<String, String> found = new LinkedHashMap<>();
		for (String skill : skills) {
			String name = index.get(comparable(skill));
			if (name != null) {
				found.putIfAbsent(comparable(skill), name);
			}
		}
		return new ArrayList<>(found.values());
	}

	/**
	 * Lower case, no accents, and only letters, digits, {@code +} and {@code #}: so
	 * {@code sql-server} and "SQL Server" match, {@code ci-cd} and "CI/CD" match, and
	 * "C#" is not "C".
	 */
	static String comparable(String value) {
		return NameMatcher.normalize(value).replaceAll("[^a-z0-9+#]", "");
	}

	// ---- helpers

	/** Text of a field; null if it is absent, null, blank or not a simple value. */
	static String text(JsonNode node, String field) {
		JsonNode value = node.get(field);
		if (value == null || value.isNull() || !value.isValueNode()) {
			return null;
		}
		String text = value.asString().trim();
		return text.isEmpty() ? null : text;
	}

	/** The texts of a list; a single value counts as a list of one. */
	private static List<String> texts(JsonNode node) {
		List<String> values = new ArrayList<>();
		if (node == null || node.isNull()) {
			return values;
		}
		if (node.isArray()) {
			for (JsonNode element : node) {
				addText(values, element);
			}
		}
		else {
			addText(values, node);
		}
		return values;
	}

	private static void addText(List<String> values, JsonNode node) {
		if (node != null && node.isString() && !node.asString().isBlank()) {
			values.add(node.asString().trim());
		}
	}

	private static String firstText(JsonNode node) {
		List<String> values = texts(node);
		return values.isEmpty() ? null : values.get(0);
	}

	private static String limit(String value, int max) {
		return (value == null || value.length() <= max) ? value : value.substring(0, max);
	}

	/** Lower case, no spaces, hyphens or underscores. */
	private static String compact(String value) {
		return value.trim().replaceAll("[\\s_-]", "").toLowerCase(Locale.ROOT);
	}

}
