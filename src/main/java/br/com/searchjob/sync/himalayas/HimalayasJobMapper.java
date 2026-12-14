package br.com.searchjob.sync.himalayas;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Turns one job of the Himalayas answer into a {@link Job}. It reads a JSON tree instead
 * of a fixed class, so a missing, extra or oddly typed field never breaks the item; a
 * field that cannot be read becomes null. Himalayas only lists remote jobs, so the work
 * mode is always REMOTE. Salary, contract type, city and state stay null (the salary
 * comes with a period and a currency that the table does not keep). The answer has no
 * technologies. Nothing about the person who posted the job is read.
 */
final class HimalayasJobMapper {

	/** Size of {@code job.external_id}. */
	static final int MAX_EXTERNAL_ID = 50;

	private static final int MAX_TITLE = 255;

	private static final int MAX_COMPANY = 255;

	private static final int MAX_SLUG = 255;

	private static final int MAX_URL = 1000;

	private static final String PLATFORM = "Himalayas";

	/**
	 * Above this a number of epoch seconds would be in the year 5138, so it is millis.
	 */
	private static final long MILLIS_THRESHOLD = 100_000_000_000L;

	private static final Pattern DIGITS = Pattern.compile("\\d+");

	private static final Pattern NOT_ALPHANUMERIC = Pattern.compile("[^a-z0-9]+");

	private final Clock clock;

	HimalayasJobMapper(Clock clock) {
		this.clock = clock;
	}

	/** Returns null when the item has no identifier or no title (it cannot be stored). */
	Job toJob(JsonNode item) {
		if (item == null || !item.isObject()) {
			return null;
		}
		String guid = text(item, "guid");
		String title = text(item, "title");
		if (guid == null || title == null) {
			return null;
		}
		Instant now = this.clock.instant();
		Instant expiry = toInstant(item.get("expiryDate"));
		return Job.builder()
			.source(Source.HIMALAYAS)
			.externalId(externalId(guid))
			.slug(siteLink(guid))
			.title(limit(title, MAX_TITLE))
			.company(limit(text(item, "companyName"), MAX_COMPANY))
			.platform(PLATFORM)
			.url(applicationLink(text(item, "applicationLink")))
			.description(text(item, "description"))
			.level(toLevel(item.get("seniority")))
			.area(toArea(item.get("categories")))
			.workMode(WorkMode.REMOTE)
			.publishedAt(toLocalDateTime(toInstant(item.get("pubDate"))))
			.active(expiry == null || expiry.isAfter(now))
			.syncedAt(LocalDateTime.now(this.clock))
			.build();
	}

	/**
	 * The guid as it is when it fits in 50 characters; otherwise {@code sha:} followed by
	 * 40 hexadecimal characters of its SHA-256 (160 bits, so a collision is not a real
	 * risk, and the same guid always gives the same value).
	 */
	static String externalId(String guid) {
		if (guid.length() <= MAX_EXTERNAL_ID) {
			return guid;
		}
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(guid.getBytes(StandardCharsets.UTF_8));
			return "sha:" + HexFormat.of().formatHex(digest, 0, 20);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is always available", ex);
		}
	}

	/**
	 * The guid of Himalayas is the address of the job on their site. It goes to
	 * {@code slug} (which Himalayas jobs do not otherwise use) so the screen can show the
	 * link back to the job there, as their terms ask. A guid that is not an address is
	 * not kept.
	 */
	private static String siteLink(String guid) {
		String lower = guid.toLowerCase(Locale.ROOT);
		boolean isLink = lower.startsWith("https://") || lower.startsWith("http://");
		return (isLink && guid.length() <= MAX_SLUG) ? guid : null;
	}

	/**
	 * The link is used exactly as it came, because the terms forbid changing it; one that
	 * does not fit in the column is dropped instead of cut.
	 */
	private static String applicationLink(String link) {
		return (link != null && link.length() <= MAX_URL) ? link : null;
	}

	/**
	 * {@code seniority} is a list (a string is accepted too). When several levels come,
	 * the lowest one wins, because that is the one a junior can apply to. Director and
	 * Executive have no equivalent and are ignored.
	 */
	static Level toLevel(JsonNode seniority) {
		Level lowest = null;
		for (String value : texts(seniority)) {
			Level level = switch (normalize(value)) {
				case "entrylevel", "entry" -> Level.JUNIOR;
				case "midlevel", "mid" -> Level.MID;
				case "senior" -> Level.SENIOR;
				case "manager" -> Level.COORDINATOR;
				default -> null;
			};
			if (level != null && (lowest == null || level.compareTo(lowest) < 0)) {
				lowest = level;
			}
		}
		return lowest;
	}

	/**
	 * The first category that matches an area wins; no match gives null. The category
	 * names are not documented, so the match is by words ("Backend-Developer" and "Back
	 * End Engineer" both give BACKEND).
	 */
	static Area toArea(JsonNode categories) {
		for (String category : texts(categories)) {
			Area area = areaOf(category);
			if (area != null) {
				return area;
			}
		}
		return null;
	}

	private static Area areaOf(String category) {
		String lower = Normalizer.normalize(category, Normalizer.Form.NFD)
			.replaceAll("\\p{M}", "")
			.toLowerCase(Locale.ROOT);
		List<String> words = List.of(NOT_ALPHANUMERIC.split(lower));
		String joined = String.join("", words);
		if (joined.contains("fullstack")) {
			return Area.FULLSTACK;
		}
		if (joined.contains("backend")) {
			return Area.BACKEND;
		}
		if (joined.contains("frontend")) {
			return Area.FRONTEND;
		}
		if (joined.contains("mobile") || words.contains("android") || words.contains("ios")) {
			return Area.MOBILE;
		}
		if (joined.contains("devops") || words.contains("sre")) {
			return Area.DEVOPS;
		}
		if (joined.contains("qualityassurance") || words.contains("qa") || joined.contains("tester")) {
			return Area.QA;
		}
		if (joined.contains("security")) {
			return Area.SECURITY;
		}
		if (joined.contains("machinelearning") || joined.contains("artificialintelligence") || words.contains("ai")
				|| words.contains("ml")) {
			return Area.AI;
		}
		if (words.contains("data")) {
			return Area.DATA;
		}
		if (joined.contains("productmanag") || joined.contains("productowner")) {
			return Area.PRODUCT;
		}
		if (joined.contains("customersuccess") || joined.contains("customersupport")
				|| joined.contains("customerexperience")) {
			return Area.CX;
		}
		return null;
	}

	/**
	 * Date as epoch seconds (or milliseconds), as a number or a string of digits, or as
	 * text in ISO-8601 (with an offset, or without one, taken as UTC) or in the RFC-1123
	 * format. Unreadable gives null.
	 */
	static Instant toInstant(JsonNode node) {
		if (node == null || node.isNull() || node.isMissingNode()) {
			return null;
		}
		if (node.isNumber()) {
			return fromEpoch(node.longValue());
		}
		if (!node.isString()) {
			return null;
		}
		String value = node.asString().trim();
		if (value.isEmpty()) {
			return null;
		}
		if (DIGITS.matcher(value).matches()) {
			try {
				return fromEpoch(Long.parseLong(value));
			}
			catch (NumberFormatException ex) {
				return null;
			}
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
			// next format
		}
		try {
			return OffsetDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
		}
		catch (DateTimeParseException ex) {
			return null;
		}
	}

	private static Instant fromEpoch(long value) {
		if (value <= 0) {
			return null;
		}
		return (value > MILLIS_THRESHOLD) ? Instant.ofEpochMilli(value) : Instant.ofEpochSecond(value);
	}

	/** In the zone of the clock, like {@code syncedAt}. */
	private LocalDateTime toLocalDateTime(Instant instant) {
		return (instant == null) ? null : LocalDateTime.ofInstant(instant, this.clock.getZone());
	}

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

	private static String limit(String value, int max) {
		return (value == null || value.length() <= max) ? value : value.substring(0, max);
	}

	/** Lower case, no accents, no spaces, hyphens or underscores. */
	private static String normalize(String value) {
		return Normalizer.normalize(value.trim(), Normalizer.Form.NFD)
			.replaceAll("\\p{M}", "")
			.replaceAll("[\\s_-]", "")
			.toLowerCase(Locale.ROOT);
	}

}
