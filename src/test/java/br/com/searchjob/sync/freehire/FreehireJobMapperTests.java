package br.com.searchjob.sync.freehire;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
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
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Invented JSON only: nothing here comes from the real freehire. */
class FreehireJobMapperTests {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-16T12:00:00Z"), ZoneOffset.UTC);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final FreehireJobMapper mapper = new FreehireJobMapper(CLOCK);

	private static JsonNode json(String text) {
		return JSON.readTree(text);
	}

	private Job map(String text) {
		return this.mapper.toJob(json(text));
	}

	private static final String FULL = """
			{
			  "public_slug": "dev-java-junior-ab12",
			  "source": "linkedin",
			  "title": "Desenvolvedor Java Junior de Teste",
			  "company": "Empresa Ficticia",
			  "location": "Lisboa, Portugal",
			  "description": "<p>Descricao <b>completa</b></p>",
			  "apply_url": "https://exemplo.invalid/candidatar?id=1&ref=x",
			  "countries": ["pt"],
			  "cities": ["Lisboa", "Porto"],
			  "work_mode": "hybrid",
			  "skills": ["java", "sql-server", "agile"],
			  "experience_level": "junior",
			  "category": "backend",
			  "engagement": ["clt"],
			  "posted_at": "2026-12-14T09:30:00Z",
			  "closed_at": null,
			  "employment_type": "full_time",
			  "reality": {"score": 3},
			  "views": 120,
			  "recruiter": {"name": "Pessoa Ficticia", "email": "pessoa@exemplo.invalid"},
			  "campo_novo": {"a": 1}
			}
			""";

	@Test
	void mapsEveryFieldOfTheJob() {
		Job job = map(FULL);

		assertThat(job.getSource()).isEqualTo(Source.FREEHIRE);
		assertThat(job.getExternalId()).isEqualTo("dev-java-junior-ab12");
		assertThat(job.getSlug()).isEqualTo("dev-java-junior-ab12");
		assertThat(job.getTitle()).isEqualTo("Desenvolvedor Java Junior de Teste");
		assertThat(job.getCompany()).isEqualTo("Empresa Ficticia");
		assertThat(job.getPlatform()).isEqualTo("linkedin");
		assertThat(job.getDescription()).isEqualTo("<p>Descricao <b>completa</b></p>");
		assertThat(job.getUrl()).isEqualTo("https://exemplo.invalid/candidatar?id=1&ref=x");
		assertThat(job.getCity()).isEqualTo("Lisboa");
		assertThat(job.getState()).isNull();
		assertThat(job.getLevel()).isEqualTo(Level.JUNIOR);
		assertThat(job.getArea()).isEqualTo(Area.BACKEND);
		assertThat(job.getWorkMode()).isEqualTo(WorkMode.HYBRID);
		assertThat(job.getContractType()).isEqualTo(ContractType.CLT);
		assertThat(job.getPublishedAt()).isEqualTo(LocalDateTime.of(2026, 12, 14, 9, 30));
		assertThat(job.isActive()).isTrue();
		assertThat(job.getSyncedAt()).isEqualTo(LocalDateTime.of(2026, 12, 16, 12, 0));
	}

	@Test
	void salaryStaysNullAndNothingAboutThePersonIsKept() {
		Job job = map(FULL);

		assertThat(job.getSalaryMin()).isNull();
		assertThat(job.getSalaryMax()).isNull();
		assertThat(job).usingRecursiveComparison()
			.ignoringFields("id")
			.isEqualTo(Job.builder()
				.source(Source.FREEHIRE)
				.externalId("dev-java-junior-ab12")
				.slug("dev-java-junior-ab12")
				.title("Desenvolvedor Java Junior de Teste")
				.company("Empresa Ficticia")
				.platform("linkedin")
				.url("https://exemplo.invalid/candidatar?id=1&ref=x")
				.description("<p>Descricao <b>completa</b></p>")
				.level(Level.JUNIOR)
				.area(Area.BACKEND)
				.workMode(WorkMode.HYBRID)
				.contractType(ContractType.CLT)
				.city("Lisboa")
				.publishedAt(LocalDateTime.of(2026, 12, 14, 9, 30))
				.active(true)
				.syncedAt(LocalDateTime.of(2026, 12, 16, 12, 0))
				.build());
	}

	@Test
	void onlyTheSlugAndTheTitleAreRequired() {
		Job job = map("{\"public_slug\": \"a1\", \"title\": \"Vaga minima\"}");

		assertThat(job).isNotNull();
		assertThat(job.getExternalId()).isEqualTo("a1");
		assertThat(job.getCompany()).isNull();
		assertThat(job.getPlatform()).isEqualTo("freehire");
		assertThat(job.getUrl()).isNull();
		assertThat(job.getDescription()).isNull();
		assertThat(job.getLevel()).isNull();
		assertThat(job.getArea()).isNull();
		assertThat(job.getWorkMode()).isNull();
		assertThat(job.getContractType()).isNull();
		assertThat(job.getCity()).isNull();
		assertThat(job.getPublishedAt()).isNull();
		assertThat(job.isActive()).isTrue();
	}

	@Test
	void itemWithoutSlugOrTitleOrNotAnObjectIsDiscarded() {
		assertThat(map("{\"title\": \"Sem slug\"}")).isNull();
		assertThat(map("{\"public_slug\": \"a1\"}")).isNull();
		assertThat(map("{\"public_slug\": \"  \", \"title\": \"x\"}")).isNull();
		assertThat(map("{\"public_slug\": \"a1\", \"title\": \"  \"}")).isNull();
		assertThat(map("{\"public_slug\": {\"a\": 1}, \"title\": \"x\"}")).isNull();
		assertThat(map("null")).isNull();
		assertThat(map("\"texto\"")).isNull();
		assertThat(map("[1]")).isNull();
		assertThat(this.mapper.toJob(null)).isNull();
	}

	@Test
	void fieldsWithStrangeTypesBecomeNullInsteadOfBreakingTheItem() {
		Job job = map("""
				{"public_slug": "a1", "title": "Vaga", "company": ["x"], "source": {"a": 1},
				 "description": {"html": "x"}, "apply_url": 42, "cities": "Porto", "work_mode": ["remote"],
				 "experience_level": 3, "category": ["backend"], "engagement": {"a": 1}, "posted_at": 1793962200,
				 "closed_at": {"a": 1}, "skills": 7}
				""");

		assertThat(job).isNotNull();
		assertThat(job.getCompany()).isNull();
		assertThat(job.getPlatform()).isEqualTo("freehire");
		assertThat(job.getDescription()).isNull();
		assertThat(job.getUrl()).isNull();
		// a single value in place of the list counts as a list of one
		assertThat(job.getCity()).isEqualTo("Porto");
		assertThat(job.getWorkMode()).isNull();
		assertThat(job.getLevel()).isNull();
		assertThat(job.getArea()).isNull();
		assertThat(job.getContractType()).isNull();
		assertThat(job.getPublishedAt()).isNull();
		assertThat(job.isActive()).isTrue();
	}

	@Test
	void jobWithClosedAtFilledIsInactive() {
		Job job = map("{\"public_slug\": \"a1\", \"title\": \"Vaga\", \"closed_at\": \"2026-12-15T10:00:00Z\"}");

		assertThat(job.isActive()).isFalse();
	}

	@Test
	void closedAtOfAStrangeTypeNeverClosesTheJob() {
		for (String value : List.of("false", "true", "0", "1", "{\"a\": 1}", "[\"x\"]", "1793962200")) {
			Job job = map("{\"public_slug\": \"a1\", \"title\": \"Vaga\", \"closed_at\": " + value + "}");

			assertThat(job.isActive()).as("closed_at = %s", value).isTrue();
		}
		// a text that is not blank is the only thing that closes it
		assertThat(map("{\"public_slug\": \"a1\", \"title\": \"Vaga\", \"closed_at\": \"false\"}").isActive())
			.isFalse();
	}

	@Test
	void blankOrNullClosedAtMeansOpen() {
		assertThat(map("{\"public_slug\": \"a1\", \"title\": \"Vaga\", \"closed_at\": null}").isActive()).isTrue();
		assertThat(map("{\"public_slug\": \"a1\", \"title\": \"Vaga\", \"closed_at\": \"\"}").isActive()).isTrue();
	}

	@Test
	void slugWithUpTo50CharactersIsTheExternalId() {
		String slug = "a".repeat(50);

		Job job = map("{\"public_slug\": \"" + slug + "\", \"title\": \"Vaga\"}");

		assertThat(job.getExternalId()).isEqualTo(slug);
		assertThat(job.getSlug()).isEqualTo(slug);
	}

	@Test
	void longSlugBecomesAShaOfItAsExternalIdAndStaysWholeInTheSlug() {
		String slug = "vaga-muito-longa-" + "b".repeat(60);

		Job job = map("{\"public_slug\": \"" + slug + "\", \"title\": \"Vaga\"}");

		assertThat(job.getExternalId()).matches("sha:[0-9a-f]{40}").hasSizeLessThanOrEqualTo(50);
		assertThat(job.getExternalId()).isEqualTo(FreehireJobMapper.externalId(slug));
		assertThat(job.getSlug()).isEqualTo(slug);
	}

	@Test
	void sameLongSlugAlwaysGivesTheSameIdAndDifferentOnesGiveDifferentIds() {
		String slug = "c".repeat(80);

		assertThat(FreehireJobMapper.externalId(slug)).isEqualTo(FreehireJobMapper.externalId(slug));
		assertThat(FreehireJobMapper.externalId(slug)).isNotEqualTo(FreehireJobMapper.externalId(slug + "d"));
	}

	@Test
	void slugAbove255IsNotKeptInTheSlugColumnButStillGivesAnId() {
		String slug = "d".repeat(300);

		Job job = map("{\"public_slug\": \"" + slug + "\", \"title\": \"Vaga\"}");

		assertThat(job.getSlug()).isNull();
		assertThat(job.getExternalId()).matches("sha:[0-9a-f]{40}");
	}

	@Test
	void longTextsAreCutToTheColumnSizes() {
		Job job = map(
				"{\"public_slug\": \"a1\", \"title\": \"" + "t".repeat(400) + "\", \"company\": \"" + "c".repeat(400)
						+ "\", \"source\": \"" + "p".repeat(80) + "\", \"cities\": [\"" + "x".repeat(150) + "\"]}");

		assertThat(job.getTitle()).hasSize(255);
		assertThat(job.getCompany()).hasSize(255);
		assertThat(job.getPlatform()).hasSize(50);
		assertThat(job.getCity()).hasSize(100);
	}

	@Test
	void applicationLinkIsKeptOnlyIfItIsAWebAddressThatFits() {
		String tooLong = "https://exemplo.invalid/" + "x".repeat(1000);

		assertThat(map("{\"public_slug\": \"a1\", \"title\": \"V\", \"apply_url\": \"" + tooLong + "\"}").getUrl())
			.isNull();
		assertThat(map("{\"public_slug\": \"a1\", \"title\": \"V\", \"apply_url\": \"javascript:alert(1)\"}").getUrl())
			.isNull();
		assertThat(map("{\"public_slug\": \"a1\", \"title\": \"V\", \"apply_url\": \"http://exemplo.invalid/a\"}")
			.getUrl()).isEqualTo("http://exemplo.invalid/a");
	}

	@ParameterizedTest
	@CsvSource({ "intern,INTERN", "junior,JUNIOR", "middle,MID", "mid,MID", "senior,SENIOR", "lead,TECH_LEAD",
			"staff,STAFF", "principal,SPECIALIST", "Junior,JUNIOR", "MIDDLE,MID" })
	void experienceLevelMapsToOurLevels(String value, Level expected) {
		Job job = map("{\"public_slug\": \"a1\", \"title\": \"V\", \"experience_level\": \"" + value + "\"}");

		assertThat(job.getLevel()).isEqualTo(expected);
	}

	@Test
	void unknownLevelIsNullAndTheEnrichmentSeniorityIsTheFallback() {
		assertThat(map("{\"public_slug\": \"a1\", \"title\": \"V\", \"experience_level\": \"guru\"}").getLevel())
			.isNull();
		assertThat(map("""
				{"public_slug": "a1", "title": "V", "enrichment": {"seniority": "senior"}}
				""").getLevel()).isEqualTo(Level.SENIOR);
		assertThat(map("""
				{"public_slug": "a1", "title": "V", "experience_level": "junior", "enrichment": {"seniority": "senior"}}
				""").getLevel()).isEqualTo(Level.JUNIOR);
		assertThat(map("""
				{"public_slug": "a1", "title": "V", "experience_level": "guru", "enrichment": {"seniority": "middle"}}
				""").getLevel()).isEqualTo(Level.MID);
		assertThat(map("""
				{"public_slug": "a1", "title": "V", "enrichment": "senior"}
				""").getLevel()).isNull();
	}

	@ParameterizedTest
	@CsvSource({ "backend,BACKEND", "frontend,FRONTEND", "fullstack,FULLSTACK", "mobile,MOBILE", "devops,DEVOPS",
			"qa,QA", "security,SECURITY", "data_engineering,DATA", "data-science,DATA", "machine_learning,AI",
			"product,PRODUCT", "customer_success,CX", "Back_End,BACKEND" })
	void categoryMapsToOurAreasWhenThereIsOne(String value, Area expected) {
		Job job = map("{\"public_slug\": \"a1\", \"title\": \"V\", \"category\": \"" + value + "\"}");

		assertThat(job.getArea()).isEqualTo(expected);
	}

	@Test
	void genericCategoryHasNoArea() {
		assertThat(map("{\"public_slug\": \"a1\", \"title\": \"V\", \"category\": \"software_engineering\"}").getArea())
			.isNull();
	}

	@ParameterizedTest
	@CsvSource({ "remote,REMOTE", "hybrid,HYBRID", "onsite,ONSITE", "on-site,ONSITE", "Remote,REMOTE" })
	void workModeMapsToOurWorkModes(String value, WorkMode expected) {
		Job job = map("{\"public_slug\": \"a1\", \"title\": \"V\", \"work_mode\": \"" + value + "\"}");

		assertThat(job.getWorkMode()).isEqualTo(expected);
	}

	@Test
	void unknownWorkModeIsNull() {
		assertThat(map("{\"public_slug\": \"a1\", \"title\": \"V\", \"work_mode\": \"anywhere\"}").getWorkMode())
			.isNull();
	}

	@Test
	void engagementGivesCltOrPjAndIgnoresTheRest() {
		assertThat(map("{\"public_slug\": \"a1\", \"title\": \"V\", \"engagement\": [\"pj\"]}").getContractType())
			.isEqualTo(ContractType.PJ);
		assertThat(map("{\"public_slug\": \"a1\", \"title\": \"V\", \"engagement\": [\"freelance\", \"clt\"]}")
			.getContractType()).isEqualTo(ContractType.CLT);
		assertThat(
				map("{\"public_slug\": \"a1\", \"title\": \"V\", \"engagement\": [\"pj\", \"clt\"]}").getContractType())
			.isEqualTo(ContractType.PJ);
		assertThat(
				map("{\"public_slug\": \"a1\", \"title\": \"V\", \"engagement\": [\"freelance\"]}").getContractType())
			.isNull();
		assertThat(map("{\"public_slug\": \"a1\", \"title\": \"V\", \"engagement\": []}").getContractType()).isNull();
	}

	@Test
	void postedAtAcceptsOffsetAndNoOffsetAndIgnoresGarbage() {
		assertThat(map("{\"public_slug\": \"a1\", \"title\": \"V\", \"posted_at\": \"2026-12-14T12:00:00+02:00\"}")
			.getPublishedAt()).isEqualTo(LocalDateTime.of(2026, 12, 14, 10, 0));
		assertThat(map("{\"public_slug\": \"a1\", \"title\": \"V\", \"posted_at\": \"2026-12-14T12:00:00.123456\"}")
			.getPublishedAt()).isEqualTo(LocalDateTime.of(2026, 12, 14, 12, 0, 0, 123_456_000));
		assertThat(map("{\"public_slug\": \"a1\", \"title\": \"V\", \"posted_at\": \"ontem\"}").getPublishedAt())
			.isNull();
	}

	// ---- skills and technologies

	@Test
	void skillsAreReadAsTheyCame() {
		assertThat(FreehireJobMapper.skills(json(FULL))).containsExactly("java", "sql-server", "agile");
		assertThat(FreehireJobMapper.skills(json("{\"skills\": [\"a\", null, 3, \" \", \"b\"]}"))).containsExactly("a",
				"b");
		assertThat(FreehireJobMapper.skills(json("{}"))).isEmpty();
		assertThat(FreehireJobMapper.skills(null)).isEmpty();
	}

	@Test
	void onlySkillsThatAreInTheTableBecomeTechnologiesWithTheNameOfTheTable() {
		Map<String, String> index = FreehireJobMapper
			.technologyIndex(List.of("Java", "SQL Server", "CI/CD", "Node.js", "C#", "Spring Boot"));

		assertThat(FreehireJobMapper.knownTechnologies(
				List.of("java", "sql-server", "ci-cd", "node-js", "c-sharp", "agile", "user-stories", "spring_boot"),
				index))
			.containsExactly("Java", "SQL Server", "CI/CD", "Node.js", "Spring Boot");
	}

	@Test
	void technologyComparisonIgnoresCaseAccentsHyphensSpacesAndSlashes() {
		Map<String, String> index = FreehireJobMapper.technologyIndex(List.of("Gestão de Projetos", "SQL Server"));

		assertThat(
				FreehireJobMapper.knownTechnologies(List.of("GESTAO-DE-PROJETOS", "sql server", "SQL/Server"), index))
			.containsExactly("Gestão de Projetos", "SQL Server");
	}

	@Test
	void shortNamesAreNotConfusedWithLongerOnes() {
		Map<String, String> index = FreehireJobMapper.technologyIndex(List.of("C", "C#", "Java"));

		assertThat(FreehireJobMapper.knownTechnologies(List.of("c#", "javascript", "java-script"), index))
			.containsExactly("C#");
	}

	@Test
	void sameTechnologyTwiceInTheSkillsCountsOnce() {
		Map<String, String> index = FreehireJobMapper.technologyIndex(List.of("Docker"));

		assertThat(FreehireJobMapper.knownTechnologies(List.of("docker", "Docker", "DOCKER"), index))
			.containsExactly("Docker");
	}

	@Test
	void emptyTableOrNoSkillsGiveNoTechnologies() {
		assertThat(FreehireJobMapper.knownTechnologies(List.of("java"), FreehireJobMapper.technologyIndex(List.of())))
			.isEmpty();
		assertThat(FreehireJobMapper.knownTechnologies(List.of(), FreehireJobMapper.technologyIndex(List.of("Java"))))
			.isEmpty();
		assertThat(FreehireJobMapper.technologyIndex(Arrays.asList("Java", null, " ", "!!!"))).hasSize(1);
	}

}
