package br.com.searchjob.sync.apibr;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Mapping of one invented issue to a job. */
class ApiBrJobMapperTests {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-10T12:00:00Z"), ZoneOffset.UTC);

	private final JsonMapper jsonMapper = JsonMapper.builder().build();

	private final ApiBrJobMapper mapper = new ApiBrJobMapper(CLOCK);

	private JsonNode json(String text) {
		return this.jsonMapper.readTree(text);
	}

	private static final String FULL_ISSUE = """
			{
			  "title": "Desenvolvedor Java Junior (Remoto)",
			  "url": "https://github.com/exemplo-org/vagas-exemplo/issues/123",
			  "created_at": "2026-12-01T10:30:00Z",
			  "updated_at": "2026-12-05T08:00:00Z",
			  "comments": 4,
			  "user": { "login": "pessoa-ficticia", "id": 1 },
			  "labels": [
			    { "name": "Java", "type": "label", "color": "ffffff" },
			    { "name": "Júnior", "type": "label", "color": "ffffff" },
			    { "name": "Remoto", "type": "label", "color": "ffffff" },
			    { "name": "CLT", "type": "label", "color": "ffffff" },
			    { "name": "backend", "type": "topic", "color": "ffffff" },
			    { "name": "Python", "type": "APIBr", "color": "ffffff" }
			  ],
			  "repository": { "full_name": "exemplo-org/vagas-exemplo" },
			  "campo_novo": [1, 2, 3]
			}
			""";

	@Test
	void mapsTheFieldsTheIssueBrings() {
		ApiBrJobMapper.Mapped mapped = this.mapper.toJob(json(FULL_ISSUE), "exemplo-org/vagas-exemplo");

		Job job = mapped.job();
		assertThat(job.getSource()).isEqualTo(Source.API_BR);
		assertThat(job.getExternalId()).isEqualTo("exemplo-org/vagas-exemplo#123");
		assertThat(job.getTitle()).isEqualTo("Desenvolvedor Java Junior (Remoto)");
		assertThat(job.getUrl()).isEqualTo("https://github.com/exemplo-org/vagas-exemplo/issues/123");
		assertThat(job.getPlatform()).isEqualTo("exemplo-org/vagas-exemplo");
		assertThat(job.getPublishedAt()).isEqualTo(LocalDateTime.of(2026, 12, 1, 10, 30));
		assertThat(job.getSyncedAt()).isEqualTo(LocalDateTime.of(2026, 12, 10, 12, 0));
		assertThat(job.isActive()).isTrue();
		assertThat(job.getLevel()).isEqualTo(Level.JUNIOR);
		assertThat(job.getWorkMode()).isEqualTo(WorkMode.REMOTE);
		assertThat(job.getContractType()).isEqualTo(ContractType.CLT);
	}

	@Test
	void fieldsTheSourceDoesNotBringStayNull() {
		Job job = this.mapper.toJob(json(FULL_ISSUE), "exemplo-org/vagas-exemplo").job();

		assertThat(job.getDescription()).isNull();
		assertThat(job.getCompany()).isNull();
		assertThat(job.getCity()).isNull();
		assertThat(job.getState()).isNull();
		assertThat(job.getSalaryMin()).isNull();
		assertThat(job.getSalaryMax()).isNull();
		assertThat(job.getArea()).isNull();
		assertThat(job.getSlug()).isNull();
	}

	@Test
	void onlyLabelsOfTypeLabelCountAndTechnologiesComeBack() {
		ApiBrJobMapper.Mapped mapped = this.mapper.toJob(json(FULL_ISSUE), null);

		// "Python" has type APIBr and "backend" has type topic: both are ignored
		assertThat(mapped.technologies()).containsExactly("Java");
	}

	@Test
	void labelsWithoutTypeAndPlainStringLabelsAreAccepted() {
		ApiBrJobMapper.Mapped mapped = this.mapper.toJob(json("""
				{"title": "Vaga", "url": "https://exemplo.test/1",
				 "labels": [{"name": "Docker"}, "Python", {"type": "label"}, 5, null]}
				"""), null);

		assertThat(mapped.technologies()).containsExactly("Docker", "Python");
	}

	@Test
	void brokenLinkLabelMakesTheJobInactive() {
		Job job = this.mapper.toJob(json("""
				{"title": "Vaga", "url": "https://exemplo.test/1",
				 "labels": [{"name": "Link-quebrado", "type": "label"}]}
				"""), null).job();

		assertThat(job.isActive()).isFalse();
	}

	@Test
	void embeddedPlaceInTheLabelFillsCityAndState() {
		Job job = this.mapper.toJob(json("""
				{"title": "Vaga", "url": "https://exemplo.test/1",
				 "labels": [{"name": "Presencial - Goiânia/GO", "type": "label"}]}
				"""), null).job();

		assertThat(job.getWorkMode()).isEqualTo(WorkMode.ONSITE);
		assertThat(job.getCity()).isEqualTo("Goiânia");
		assertThat(job.getState()).isEqualTo("GO");
	}

	@Test
	void theAuthorOfTheIssueIsNeverKept() {
		Job job = this.mapper.toJob(json(FULL_ISSUE), null).job();

		assertThat(job.getTitle()).doesNotContain("pessoa-ficticia");
		assertThat(job.getUrl()).doesNotContain("pessoa-ficticia");
		assertThat(job.getCompany()).isNull();
		assertThat(job.getPlatform()).doesNotContain("pessoa-ficticia");
	}

	@Test
	void theTitleGivesTheLevelAndTheWorkModeWhenNoLabelDoes() {
		Job job = this.mapper.toJob(json("""
				{"title": "[Remoto] Desenvolvedor Java SR", "url": "https://exemplo.test/1",
				 "labels": [{"name": "Java", "type": "label"}]}
				"""), null).job();

		assertThat(job.getLevel()).isEqualTo(Level.SENIOR);
		assertThat(job.getWorkMode()).isEqualTo(WorkMode.REMOTE);
	}

	@Test
	void theLabelsWinOverTheTitleAndTheTitleFillsOnlyWhatTheyDoNotSay() {
		Job job = this.mapper.toJob(json("""
				{"title": "[Remoto] Desenvolvedor Java SR", "url": "https://exemplo.test/1",
				 "labels": [{"name": "Pleno", "type": "label"}]}
				"""), null).job();

		assertThat(job.getLevel()).isEqualTo(Level.MID);
		assertThat(job.getWorkMode()).isEqualTo(WorkMode.REMOTE);
	}

	@Test
	void withoutRepositoryThePlatformIsGithub() {
		Job job = this.mapper.toJob(json(FULL_ISSUE), null).job();

		assertThat(job.getPlatform()).isEqualTo("GITHUB");
	}

	@Test
	void aLongRepositoryNameIsCutToTheSizeOfThePlatformColumn() {
		Job job = this.mapper.toJob(json(FULL_ISSUE), "o".repeat(80)).job();

		assertThat(job.getPlatform()).hasSize(50);
	}

	@Test
	void aLongTitleIsCutTo255Characters() {
		Job job = this.mapper
			.toJob(json("{\"title\": \"" + "t".repeat(400) + "\", \"url\": \"https://exemplo.test/1\"}"), null)
			.job();

		assertThat(job.getTitle()).hasSize(255);
	}

	@Test
	void anIssueWithOnlyTitleAndUrlBecomesAnActiveJobWithNullFields() {
		Job job = this.mapper.toJob(json("{\"title\": \"Vaga\", \"url\": \"https://exemplo.test/1\"}"), null).job();

		assertThat(job.isActive()).isTrue();
		assertThat(job.getPublishedAt()).isNull();
		assertThat(job.getLevel()).isNull();
		assertThat(job.getWorkMode()).isNull();
		assertThat(job.getContractType()).isNull();
	}

	@Test
	void incompleteOrWrongItemsAreSkipped() {
		assertThat(this.mapper.toJob(json("{\"url\": \"https://exemplo.test/1\"}"), null)).isNull();
		assertThat(this.mapper.toJob(json("{\"title\": \"Vaga\"}"), null)).isNull();
		assertThat(this.mapper.toJob(json("{\"title\": \"  \", \"url\": \"https://exemplo.test/1\"}"), null)).isNull();
		assertThat(this.mapper.toJob(json("{\"title\": 5, \"url\": \"https://exemplo.test/1\"}"), null)).isNull();
		assertThat(this.mapper.toJob(json("\"texto\""), null)).isNull();
		assertThat(this.mapper.toJob(json("null"), null)).isNull();
		assertThat(this.mapper.toJob(null, null)).isNull();
	}

	@Test
	void anUrlLongerThanTheColumnIsSkipped() {
		String url = "https://exemplo.test/" + "a".repeat(1000);

		assertThat(this.mapper.toJob(json("{\"title\": \"Vaga\", \"url\": \"" + url + "\"}"), null)).isNull();
	}

	@Test
	void createdAtWithAnOffsetIsConvertedToTheClockZone() {
		Job job = this.mapper.toJob(json("""
				{"title": "Vaga", "url": "https://exemplo.test/1", "created_at": "2026-12-01T10:30:00-03:00"}
				"""), null).job();

		assertThat(job.getPublishedAt()).isEqualTo(LocalDateTime.of(2026, 12, 1, 13, 30));
	}

	@Test
	void createdAtWithoutZoneIsKeptAsIs() {
		Job job = this.mapper.toJob(json("""
				{"title": "Vaga", "url": "https://exemplo.test/1", "created_at": "2026-12-01T10:30:00"}
				"""), null).job();

		assertThat(job.getPublishedAt()).isEqualTo(LocalDateTime.of(2026, 12, 1, 10, 30));
	}

	@Test
	void unreadableCreatedAtBecomesNull() {
		Job job = this.mapper.toJob(json("""
				{"title": "Vaga", "url": "https://exemplo.test/1", "created_at": "ontem"}
				"""), null).job();

		assertThat(job.getPublishedAt()).isNull();
	}

	@Test
	void githubIssueLinksBecomeOwnerRepoAndNumberInLowerCase() {
		assertThat(ApiBrJobMapper.externalId("https://github.com/Backend-BR/Vagas/issues/42"))
			.isEqualTo("backend-br/vagas#42");
		assertThat(ApiBrJobMapper.externalId("https://github.com/backend-br/vagas/issues/42/"))
			.isEqualTo("backend-br/vagas#42");
		assertThat(ApiBrJobMapper.externalId("https://api.github.com/repos/backend-br/vagas/issues/42"))
			.isEqualTo("backend-br/vagas#42");
	}

	@Test
	void otherShortLinksAreUsedWithoutTheScheme() {
		assertThat(ApiBrJobMapper.externalId("https://exemplo.test/vaga/1")).isEqualTo("exemplo.test/vaga/1");
	}

	@Test
	void aLongIdBecomesAStableHashThatFitsTheColumn() {
		String url = "https://github.com/organizacao-com-nome-muito-comprido/repositorio-de-vagas-com-nome-longo/issues/123456";

		String id = ApiBrJobMapper.externalId(url);

		assertThat(id).startsWith("sha256:").hasSize(47);
		assertThat(id.length()).isLessThanOrEqualTo(50);
		assertThat(ApiBrJobMapper.externalId(url)).isEqualTo(id);
		assertThat(ApiBrJobMapper.externalId(url + "7")).isNotEqualTo(id);
	}

	@Test
	void everyExternalIdFitsInFiftyCharacters() {
		for (String url : new String[] { "https://x.test/" + "a".repeat(300), "http://github.com/a/b/issues/1",
				"https://github.com/" + "o".repeat(60) + "/r/issues/9" }) {
			assertThat(ApiBrJobMapper.externalId(url).length()).isLessThanOrEqualTo(50);
		}
	}

	@Test
	void unknownLabelsMatchingTheTableBecomeTechnologiesAndTheRestIsReported() {
		JsonNode issue = json("""
				{"title": "Vaga de teste", "url": "https://github.com/exemplo-org/vagas-exemplo/issues/7",
				 "labels": [{"name": "Kotlin", "type": "label"}, {"name": "Tecnologia-Exemplo", "type": "label"},
				            {"name": "Assunto Sem Traducao", "type": "label"}, {"name": "Python", "type": "topic"}]}
				""");
		Map<String, String> table = ApiBrLabelTranslator.technologyIndex(List.of("Tecnologia Exemplo"));

		ApiBrJobMapper.Mapped mapped = this.mapper.toJob(issue, null, table);

		assertThat(mapped.technologies()).containsExactly("Kotlin", "Tecnologia Exemplo");
		assertThat(mapped.unmapped()).containsExactly("assunto sem traducao");
	}

	@Test
	void withoutATableOnlyTheDictionaryGivesTechnologies() {
		JsonNode issue = json("""
				{"title": "Vaga de teste", "url": "https://github.com/exemplo-org/vagas-exemplo/issues/8",
				 "labels": [{"name": "Tecnologia-Exemplo", "type": "label"}]}
				""");

		ApiBrJobMapper.Mapped mapped = this.mapper.toJob(issue, null);

		assertThat(mapped.technologies()).isEmpty();
		assertThat(mapped.unmapped()).containsExactly("tecnologia exemplo");
	}

}
