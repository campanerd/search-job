package br.com.searchjob.sync.himalayas;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/** Invented JSON only: nothing here comes from the real Himalayas. */
class HimalayasJobMapperTests {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-10T12:00:00Z"), ZoneOffset.UTC);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final HimalayasJobMapper mapper = new HimalayasJobMapper(CLOCK);

	private static JsonNode json(String text) {
		return JSON.readTree(text);
	}

	private Job map(String text) {
		return this.mapper.toJob(json(text));
	}

	private static final String FULL = """
			{
			  "guid": "https://himalayas.app/companies/empresa-ficticia/jobs/dev-java-1",
			  "title": "Desenvolvedor Java de Teste",
			  "excerpt": "Resumo",
			  "description": "<p>Descricao <b>completa</b></p>",
			  "companyName": "Empresa Ficticia",
			  "employmentType": "Full Time",
			  "seniority": ["Entry-level"],
			  "categories": ["Backend-Developer"],
			  "parentCategories": ["Software-Engineering"],
			  "locationRestrictions": ["Brazil"],
			  "minSalary": 1000,
			  "maxSalary": 2000,
			  "salaryPeriod": "month",
			  "currency": "USD",
			  "pubDate": 1793962200,
			  "expiryDate": 1799000000,
			  "applicationLink": "https://example.com/apply?id=1&ref=x",
			  "campo_novo": {"a": 1}
			}
			""";

	@Test
	void mapsEveryFieldOfTheJob() {
		Job job = map(FULL);

		assertThat(job.getSource()).isEqualTo(Source.HIMALAYAS);
		// the guid has more than 50 characters, so the id is its hash
		assertThat(job.getExternalId()).matches("sha:[0-9a-f]{40}");
		assertThat(job.getTitle()).isEqualTo("Desenvolvedor Java de Teste");
		assertThat(job.getCompany()).isEqualTo("Empresa Ficticia");
		assertThat(job.getPlatform()).isEqualTo("Himalayas");
		assertThat(job.getDescription()).isEqualTo("<p>Descricao <b>completa</b></p>");
		assertThat(job.getUrl()).isEqualTo("https://example.com/apply?id=1&ref=x");
		assertThat(job.getWorkMode()).isEqualTo(WorkMode.REMOTE);
		assertThat(job.getLevel()).isEqualTo(Level.JUNIOR);
		assertThat(job.getArea()).isEqualTo(Area.BACKEND);
		assertThat(job.getPublishedAt()).isEqualTo(LocalDateTime.of(2026, 11, 6, 10, 50));
		assertThat(job.isActive()).isTrue();
		assertThat(job.getSyncedAt()).isEqualTo(LocalDateTime.of(2026, 11, 10, 12, 0));
	}

	@Test
	void salaryContractAndPlaceStayNullAndThereAreNoTechnologyFields() {
		Job job = map(FULL);

		assertThat(job.getSalaryMin()).isNull();
		assertThat(job.getSalaryMax()).isNull();
		assertThat(job.getContractType()).isNull();
		assertThat(job.getCity()).isNull();
		assertThat(job.getState()).isNull();
	}

	@Test
	void guidThatIsAnAddressGoesToSlugAsTheLinkBackToHimalayas() {
		assertThat(map(FULL).getSlug()).isEqualTo("https://himalayas.app/companies/empresa-ficticia/jobs/dev-java-1");
		assertThat(map("""
				{"guid": "abc-123", "title": "Vaga"}
				""").getSlug()).isNull();
	}

	@Test
	void applicationLinkIsKeptExactlyAsItCame() {
		Job job = map("""
				{"guid": "g1", "title": "Vaga", "applicationLink": "  HTTPS://Example.com/Apply?a=1&b=%20x#frag "}
				""");

		assertThat(job.getUrl()).isEqualTo("HTTPS://Example.com/Apply?a=1&b=%20x#frag");
	}

	@Test
	void applicationLinkTooLongForTheColumnIsDroppedNotCut() {
		Job job = map("{\"guid\": \"g1\", \"title\": \"Vaga\", \"applicationLink\": \"https://e.com/" + "a".repeat(1000)
				+ "\"}");

		assertThat(job.getUrl()).isNull();
	}

	@Test
	void shortGuidIsUsedAsTheExternalId() {
		assertThat(HimalayasJobMapper.externalId("abc-123")).isEqualTo("abc-123");
		assertThat(HimalayasJobMapper.externalId("x".repeat(50))).hasSize(50);
	}

	@Test
	void longGuidBecomesAShaOf44CharactersThatIsStableAndDoesNotCollide() {
		String a = "https://himalayas.app/companies/empresa-ficticia/jobs/" + "a".repeat(40) + "-1";
		String b = "https://himalayas.app/companies/empresa-ficticia/jobs/" + "a".repeat(40) + "-2";

		String idA = HimalayasJobMapper.externalId(a);

		assertThat(idA).startsWith("sha:").hasSize(44).isEqualTo(HimalayasJobMapper.externalId(a));
		assertThat(idA).isNotEqualTo(HimalayasJobMapper.externalId(b));
		assertThat(idA).matches("sha:[0-9a-f]{40}");
	}

	@Test
	void itemWithoutGuidOrTitleOrNotAnObjectGivesNull() {
		assertThat(map("{\"title\": \"Sem guid\"}")).isNull();
		assertThat(map("{\"guid\": \"g1\"}")).isNull();
		assertThat(map("{\"guid\": \"g1\", \"title\": \"   \"}")).isNull();
		assertThat(map("{\"guid\": null, \"title\": \"Vaga\"}")).isNull();
		assertThat(map("{\"guid\": [\"g1\"], \"title\": \"Vaga\"}")).isNull();
		assertThat(map("\"texto\"")).isNull();
		assertThat(map("null")).isNull();
		assertThat(this.mapper.toJob(null)).isNull();
	}

	@Test
	void jobWithOnlyGuidAndTitleMapsWithNullsAndIsActive() {
		Job job = map("{\"guid\": \"g1\", \"title\": \"Vaga\"}");

		assertThat(job.getCompany()).isNull();
		assertThat(job.getDescription()).isNull();
		assertThat(job.getUrl()).isNull();
		assertThat(job.getLevel()).isNull();
		assertThat(job.getArea()).isNull();
		assertThat(job.getPublishedAt()).isNull();
		assertThat(job.getWorkMode()).isEqualTo(WorkMode.REMOTE);
		assertThat(job.isActive()).isTrue();
	}

	@Test
	void oddlyTypedFieldsBecomeNullInsteadOfBreakingTheItem() {
		Job job = map("""
				{"guid": "g1", "title": "Vaga", "companyName": {"x": 1}, "description": ["a"],
				 "seniority": 5, "categories": {"a": "b"}, "pubDate": true, "expiryDate": {}}
				""");

		assertThat(job).isNotNull();
		assertThat(job.getCompany()).isNull();
		assertThat(job.getDescription()).isNull();
		assertThat(job.getLevel()).isNull();
		assertThat(job.getArea()).isNull();
		assertThat(job.getPublishedAt()).isNull();
		assertThat(job.isActive()).isTrue();
	}

	@Test
	void titleAndCompanyAreCutToTheColumnSize() {
		Job job = map("{\"guid\": \"g1\", \"title\": \"" + "t".repeat(300) + "\", \"companyName\": \"" + "c".repeat(300)
				+ "\"}");

		assertThat(job.getTitle()).hasSize(255);
		assertThat(job.getCompany()).hasSize(255);
	}

	@Test
	void jobWhoseExpiryDatePassedIsInactive() {
		// 2026-11-10T11:59:59Z, one second before the clock
		assertThat(map("{\"guid\": \"g1\", \"title\": \"Vaga\", \"expiryDate\": 1794311999}").isActive()).isFalse();
	}

	@Test
	void jobThatExpiresExactlyNowIsInactiveAndOneThatExpiresLaterIsActive() {
		long now = Instant.parse("2026-11-10T12:00:00Z").getEpochSecond();

		assertThat(map("{\"guid\": \"g1\", \"title\": \"Vaga\", \"expiryDate\": " + now + "}").isActive()).isFalse();
		assertThat(map("{\"guid\": \"g1\", \"title\": \"Vaga\", \"expiryDate\": " + (now + 1) + "}").isActive())
			.isTrue();
	}

	@Test
	void unreadableOrEmptyExpiryDateKeepsTheJobActive() {
		assertThat(map("{\"guid\": \"g1\", \"title\": \"Vaga\", \"expiryDate\": \"\"}").isActive()).isTrue();
		assertThat(map("{\"guid\": \"g1\", \"title\": \"Vaga\", \"expiryDate\": \"ontem\"}").isActive()).isTrue();
		assertThat(map("{\"guid\": \"g1\", \"title\": \"Vaga\", \"expiryDate\": null}").isActive()).isTrue();
		assertThat(map("{\"guid\": \"g1\", \"title\": \"Vaga\", \"expiryDate\": 0}").isActive()).isTrue();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "Entry-level|JUNIOR", "entry level|JUNIOR", "Mid-level|MID", "MID_LEVEL|MID",
			"Senior|SENIOR", "senior|SENIOR", "Manager|COORDINATOR" })
	void mapsEverySeniorityToALevel(String seniority, Level expected) {
		assertThat(HimalayasJobMapper.toLevel(json("[\"" + seniority + "\"]"))).isEqualTo(expected);
	}

	@Test
	void directorExecutiveAndUnknownSeniorityGiveNull() {
		assertThat(HimalayasJobMapper.toLevel(json("[\"Director\"]"))).isNull();
		assertThat(HimalayasJobMapper.toLevel(json("[\"Executive\"]"))).isNull();
		assertThat(HimalayasJobMapper.toLevel(json("[\"Director\", \"Executive\"]"))).isNull();
		assertThat(HimalayasJobMapper.toLevel(json("[\"Algo novo\"]"))).isNull();
		assertThat(HimalayasJobMapper.toLevel(json("[]"))).isNull();
		assertThat(HimalayasJobMapper.toLevel(null)).isNull();
	}

	@Test
	void severalSeniorityValuesGiveTheLowestKnownLevel() {
		assertThat(HimalayasJobMapper.toLevel(json("[\"Senior\", \"Mid-level\", \"Entry-level\"]")))
			.isEqualTo(Level.JUNIOR);
		assertThat(HimalayasJobMapper.toLevel(json("[\"Director\", \"Senior\"]"))).isEqualTo(Level.SENIOR);
		assertThat(HimalayasJobMapper.toLevel(json("[\"Manager\", \"Senior\"]"))).isEqualTo(Level.SENIOR);
	}

	@Test
	void seniorityAsASingleStringIsAccepted() {
		assertThat(HimalayasJobMapper.toLevel(json("\"Mid-level\""))).isEqualTo(Level.MID);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "Backend-Developer|BACKEND", "Back End Engineer|BACKEND",
			"Frontend-Developer|FRONTEND", "Full-Stack-Developer|FULLSTACK", "Fullstack Engineer|FULLSTACK",
			"Mobile-Developer|MOBILE", "Android-Developer|MOBILE", "iOS Engineer|MOBILE", "DevOps-Engineer|DEVOPS",
			"SRE|DEVOPS", "QA-Engineer|QA", "Quality Assurance|QA", "Security-Engineer|SECURITY", "Data-Scientist|DATA",
			"Machine-Learning-Engineer|AI", "AI Engineer|AI", "Product-Manager|PRODUCT", "Customer-Success|CX" })
	void mapsCategoriesToAnArea(String category, Area expected) {
		assertThat(HimalayasJobMapper.toArea(json("[\"" + category + "\"]"))).isEqualTo(expected);
	}

	@Test
	void categoryWithoutAMatchOrWithAShortWordInsideAnotherGivesNull() {
		assertThat(HimalayasJobMapper.toArea(json("[\"Software-Engineering\"]"))).isNull();
		assertThat(HimalayasJobMapper.toArea(json("[\"Aviation\"]"))).isNull();
		assertThat(HimalayasJobMapper.toArea(json("[\"Maintenance\"]"))).isNull();
		assertThat(HimalayasJobMapper.toArea(json("[]"))).isNull();
		assertThat(HimalayasJobMapper.toArea(null)).isNull();
	}

	@Test
	void firstCategoryThatMatchesWins() {
		assertThat(HimalayasJobMapper.toArea(json("[\"Software-Engineering\", \"Frontend-Developer\", \"Backend\"]")))
			.isEqualTo(Area.FRONTEND);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|',
			value = { "1793962200|2026-11-06T10:50", "1793962200000|2026-11-06T10:50",
					"\"1793962200\"|2026-11-06T10:50", "\"2026-11-06T10:50:00Z\"|2026-11-06T10:50",
					"\"2026-11-06T11:50:00+01:00\"|2026-11-06T10:50", "\"2026-11-06T10:50:00\"|2026-11-06T10:50",
					"\"Fri, 06 Nov 2026 10:50:00 GMT\"|2026-11-06T10:50" })
	void readsTheDateInTheFormatsItMayComeIn(String json, String expected) {
		Instant instant = HimalayasJobMapper.toInstant(json(json));

		assertThat(LocalDateTime.ofInstant(instant, ZoneOffset.UTC)).isEqualTo(LocalDateTime.parse(expected));
	}

	@Test
	void unreadableDatesGiveNull() {
		assertThat(HimalayasJobMapper.toInstant(json("\"ontem\""))).isNull();
		assertThat(HimalayasJobMapper.toInstant(json("\"\""))).isNull();
		assertThat(HimalayasJobMapper.toInstant(json("-5"))).isNull();
		assertThat(HimalayasJobMapper.toInstant(json("[1]"))).isNull();
		assertThat(HimalayasJobMapper.toInstant(null)).isNull();
	}

}
