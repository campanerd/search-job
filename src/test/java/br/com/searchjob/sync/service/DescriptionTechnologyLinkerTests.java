package br.com.searchjob.sync.service;

import br.com.searchjob.job.enums.EnrichmentMethod;
import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.model.JobEnrichment;
import br.com.searchjob.job.model.JobTechnology;
import br.com.searchjob.job.repository.JobEnrichmentRepository;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Technologies found in the description of a job. Every text here is made up. No network.
 */
@SpringBootTest
class DescriptionTechnologyLinkerTests {

	/** A table of technologies like the one the sources fill. */
	private static final List<String> TABLE = List.of("Java", "JavaScript", "TypeScript", "Kotlin", "Python", "C#",
			"C++", "C", "Go", ".NET", "ASP.NET", "Node.js", "React", "React Native", "Angular", "Spring", "Spring Boot",
			"SQL", "MySQL", "PostgreSQL", "REST", "Git", "Docker", "Kubernetes", "AWS", "Microserviços");

	@Autowired
	private DescriptionTechnologyLinker linker;

	@Autowired
	private JobRepository jobRepository;

	@Autowired
	private TechnologyRepository technologyRepository;

	@Autowired
	private JobTechnologyRepository jobTechnologyRepository;

	@Autowired
	private JobEnrichmentRepository enrichmentRepository;

	@Autowired
	private TransactionTemplate transactions;

	@Autowired
	private Clock clock;

	private int sequence;

	@BeforeEach
	void prepare() {
		this.enrichmentRepository.deleteAll();
		this.jobTechnologyRepository.deleteAll();
		this.jobRepository.deleteAll();
		this.technologyRepository.deleteAll();
		TABLE.forEach((name) -> this.technologyRepository.save(new Technology(name)));
	}

	// ----- how a name is found in the text

	@Test
	void javaIsNotFoundInsideJavaScript() {
		assertThat(found("Experiência com JavaScript e Javascript no front")).containsExactly("JavaScript");
	}

	@Test
	void javaIsFoundWithVersionSlashAndComma() {
		assertThat(found("Java 17")).containsExactly("Java");
		assertThat(found("Java,")).containsExactly("Java");
		assertThat(found("Java/Kotlin")).containsExactlyInAnyOrder("Java", "Kotlin");
	}

	@Test
	void goIsNeverFoundInATextButGolangIs() {
		// NameMatcher never finds a name of one or two letters: "go" is an ordinary word
		assertThat(found("We go to the office. Go is nice")).isEmpty();
		// ...so the alias "golang" is the only way to link it
		assertThat(found("Backend em Golang")).containsExactly("Go");
	}

	@Test
	void cSharpAndCppAreFoundButPlainCIsNot() {
		assertThat(found("C# e C++ no dia a dia")).containsExactlyInAnyOrder("C#", "C++");
		assertThat(found("Conhecimento da linguagem C")).isEmpty();
		assertThat(found("C/C++ embarcado")).containsExactly("C++");
	}

	@Test
	void dotNetNeedsTheDotOrTheAliasAndNeverThePlainWordNet() {
		assertThat(found("Desenvolvimento em .NET 8")).containsExactly(".NET");
		assertThat(found("ASP.NET Core")).containsExactlyInAnyOrder(".NET", "ASP.NET");
		assertThat(found("dotnet")).containsExactly(".NET");
		assertThat(found("Dot Net")).containsExactly(".NET");
		assertThat(found("The net salary is good. Internet and Netflix too")).isEmpty();
		assertThat(found("Spring .NETTY")).containsExactly("Spring");
	}

	@Test
	void dotNetIsNotFoundInsideAnEmailOrAWebAddress() {
		assertThat(found("Envie o currículo para rh@empresa.net")).isEmpty();
		assertThat(found("Veja em www.vagas.net/123")).isEmpty();
		assertThat(found("Acesse https://x.net")).isEmpty();
		assertThat(found("Contato: rh@empresa.net, ou www.vagas.net.")).isEmpty();
		// any name inside an address is dropped, not only .NET
		assertThat(found("Escreva para rh@java.com.br")).isEmpty();
		assertThat(found("Veja https://dotnet.microsoft.com e WWW.Docker.com")).isEmpty();
		assertThat(found("Vaga Java. Currículo: rh@empresa.com")).containsExactly("Java");
		// the address does not hide a real mention in the same text
		assertThat(found("Vaga .NET 8. Envie para rh@empresa.net")).containsExactly(".NET");
		assertThat(found("<p>Stack ASP.NET</p><p>rh@empresa.net</p>")).containsExactlyInAnyOrder(".NET", "ASP.NET");
	}

	@Test
	void nodeIsFoundAsNodeJsOrNodeJsButNotAsPlainNode() {
		assertThat(found("Node.js")).containsExactly("Node.js");
		assertThat(found("NodeJS")).containsExactly("Node.js");
		// "node" alone is not an alias: it is also a node of a cluster or of a tree
		assertThat(found("Vaga para Node")).isEmpty();
		assertThat(found("Cluster Kubernetes com 3 nodes e cada node com 8 GB")).containsExactly("Kubernetes");
	}

	@Test
	void springBootLinksBothSpringAndSpringBootButSpringAloneLinksOnlySpring() {
		assertThat(found("Spring Boot")).containsExactlyInAnyOrder("Spring", "Spring Boot");
		assertThat(found("Spring")).containsExactly("Spring");
	}

	@Test
	void sqlIsNotFoundInsideMySqlOrPostgreSql() {
		assertThat(found("MySQL e PostgreSQL")).containsExactlyInAnyOrder("MySQL", "PostgreSQL");
		assertThat(found("SQL Server")).containsExactly("SQL");
	}

	@Test
	void reactNativeLinksReactToo() {
		assertThat(found("React Native")).containsExactlyInAnyOrder("React", "React Native");
		assertThat(found("React")).containsExactly("React");
	}

	@Test
	void caseAndAccentsAreIgnored() {
		assertThat(found("experiência em MICROSERVICOS, DOCKER e git")).containsExactlyInAnyOrder("Microserviços",
				"Docker", "Git");
	}

	@Test
	void htmlTagsEntitiesAndScriptsAreHandled() {
		String html = "<p>Stack: <b>Java</b> &amp; Spring&nbsp;Boot</p><ul><li>Docker</li></ul>"
				+ "<script>var kubernetes = 'aws';</script><style>.git { color: red }</style>";

		assertThat(found(html)).containsExactlyInAnyOrder("Java", "Spring", "Spring Boot", "Docker");
	}

	@Test
	void aliasesLinkOnlyWhenTheTargetExistsInTheTable() {
		assertThat(found("Cluster k8s e postgres")).containsExactlyInAnyOrder("Kubernetes", "PostgreSQL");

		// The job linked to it has to go first: the foreign key is checked
		this.jobTechnologyRepository.deleteAll();
		this.technologyRepository.delete(this.technologyRepository.findByNameIgnoreCase("Kubernetes").orElseThrow());

		assertThat(found("Cluster k8s")).isEmpty();
	}

	@Test
	void everyAliasPointsToANameOfTheTableUsedInTheseTests() {
		assertThat(DescriptionTechnologyLinker.ALIASES.values())
			.allSatisfy((target) -> assertThat(TABLE).as("alias target %s", target).contains(target));
	}

	// ----- when a job is read

	@Test
	void linksTheTechnologiesAndMarksTheJob() {
		Job job = saveJob("A1", "Vaga Java com Docker", true);
		long technologiesBefore = this.technologyRepository.count();

		boolean linked = this.linker.linkJob(job.getId(), false);

		assertThat(linked).isTrue();
		assertThat(linkedNames(job)).containsExactlyInAnyOrder("Java", "Docker");
		JobEnrichment mark = this.enrichmentRepository.findByJobId(job.getId()).get(0);
		assertThat(mark.getMethod()).isEqualTo(EnrichmentMethod.TEXT);
		assertThat(mark.getTechnologiesFound()).isEqualTo(2);
		assertThat(mark.getCreatedAt()).isNotNull();
		// never creates a technology from the text
		assertThat(this.technologyRepository.count()).isEqualTo(technologiesBefore);
	}

	@Test
	void technologiesThatAreNotInTheTableAreNotCreated() {
		Job job = saveJob("A1", "Experiência com Elixir, Phoenix e Erlang", true);

		boolean linked = this.linker.linkJob(job.getId(), false);

		assertThat(linked).isFalse();
		assertThat(this.technologyRepository.count()).isEqualTo(TABLE.size());
		assertThat(linkedNames(job)).isEmpty();
	}

	@Test
	void aReadingThatFindsNothingIsMarkedWithZero() {
		Job job = saveJob("A1", "Ótima equipe e bons benefícios", true);

		assertThat(this.linker.linkJob(job.getId(), false)).isFalse();

		assertThat(this.enrichmentRepository.findByJobId(job.getId())).singleElement()
			.satisfies((mark) -> assertThat(mark.getTechnologiesFound()).isZero());
	}

	// ----- a job without description: the title is read

	@Test
	void aJobWithoutDescriptionLinksTheTechnologiesOfTheTitle() {
		long technologiesBefore = this.technologyRepository.count();
		Job nullDescription = saveJobTitled("T1", "FullStack Java na Montreal", null, true);
		Job emptyDescription = saveJobTitled("T2", "Desenvolvedor Python Sênior - Docker", "", true);

		assertThat(this.linker.linkJob(nullDescription.getId(), false)).isTrue();
		assertThat(this.linker.linkJob(emptyDescription.getId(), false)).isTrue();

		assertThat(linkedNames(nullDescription)).containsExactly("Java");
		assertThat(linkedNames(emptyDescription)).containsExactlyInAnyOrder("Python", "Docker");
		assertThat(this.enrichmentRepository.findByJobId(emptyDescription.getId())).singleElement()
			.satisfies((mark) -> {
				assertThat(mark.getMethod()).isEqualTo(EnrichmentMethod.TEXT);
				assertThat(mark.getTechnologiesFound()).isEqualTo(2);
			});
		// never creates a technology from a title
		assertThat(this.technologyRepository.count()).isEqualTo(technologiesBefore);
	}

	@Test
	void aTitleWithATechnologyThatIsNotInTheTableCreatesNothingButIsMarkedWithZero() {
		Job job = saveJobTitled("T1", "Desenvolvedor Elixir Pleno", null, true);

		assertThat(this.linker.linkJob(job.getId(), false)).isFalse();

		assertThat(linkedNames(job)).isEmpty();
		assertThat(this.technologyRepository.count()).isEqualTo(TABLE.size());
		assertThat(this.enrichmentRepository.findByJobId(job.getId())).singleElement()
			.satisfies((mark) -> assertThat(mark.getTechnologiesFound()).isZero());
		// marked: the next run does not read it again, even if the table grows
		this.technologyRepository.save(new Technology("Elixir"));
		assertThat(this.linker.linkJob(job.getId(), false)).isFalse();
		assertThat(linkedNames(job)).isEmpty();
	}

	@Test
	void aTitleIsPlainTextSoAmpersandsAndAngleBracketsDoNotBreakTheReading() {
		assertThat(foundInTitle("Java & Docker")).containsExactlyInAnyOrder("Java", "Docker");
		assertThat(foundInTitle("Dev <Java> \"Senior\" & Git")).containsExactlyInAnyOrder("Java", "Git");
		assertThat(foundInTitle("Dev <3 Java <b")).containsExactly("Java");
		assertThat(foundInTitle("Dev Java &amp; Docker")).containsExactlyInAnyOrder("Java", "Docker");
	}

	@Test
	void falsePositivesOfAShortTitleFollowTheSameNameRulesAsADescription() {
		// "Go" and "R" (one or two letters) are never found, "Java" is not in
		// "JavaScript"
		assertThat(foundInTitle("Vamos Go! Analista R")).isEmpty();
		assertThat(foundInTitle("Desenvolvedor JavaScript")).containsExactly("JavaScript");
		assertThat(foundInTitle("Backend Golang")).containsExactly("Go");
		assertThat(foundInTitle("Analista de Internet e Netflix")).isEmpty();
	}

	@Test
	void aJobWithoutDescriptionThatGetsADescriptionLaterIsReadAgainAndKeepsTheTitleLinks() {
		Job job = saveJobTitled("T1", "Dev Java", null, true);
		assertThat(this.linker.linkJob(job.getId(), false)).isTrue();
		assertThat(linkedNames(job)).containsExactly("Java");

		// without force the title mark holds
		this.jobRepository.save(withDescription(job, "Stack: Java, Docker e Git"));
		assertThat(this.linker.linkJob(job.getId(), false)).isFalse();
		assertThat(linkedNames(job)).containsExactly("Java");

		// the detail wrote the description: forced, it is read again
		assertThat(this.linker.linkJob(job.getId(), true)).isTrue();

		assertThat(linkedNames(job)).containsExactlyInAnyOrder("Java", "Docker", "Git");
		assertThat(this.enrichmentRepository.findByJobId(job.getId())).singleElement()
			.satisfies((mark) -> assertThat(mark.getTechnologiesFound()).isEqualTo(3));
	}

	@Test
	void aTitleReadingWithNothingFoundIsReadAgainByForceWhenTheDescriptionArrives() {
		Job job = saveJobTitled("T1", "Analista de sistemas", null, true);
		assertThat(this.linker.linkJob(job.getId(), false)).isFalse();
		this.jobRepository.save(withDescription(job, "Stack Java"));

		assertThat(this.linker.linkJob(job.getId(), true)).isTrue();

		assertThat(linkedNames(job)).containsExactly("Java");
	}

	@Test
	void technologiesFromTheSourceOrTheAiAreNotTouchedByAForcedReadingEvenWithATextMark() {
		Job job = saveJobTitled("T1", "Dev Java", null, true);
		this.linker.linkJob(job.getId(), false);
		this.enrichmentRepository
			.save(new JobEnrichment(job.getId(), EnrichmentMethod.AI, 1, LocalDateTime.now(this.clock)));
		this.jobRepository.save(withDescription(job, "Stack: Docker"));

		assertThat(this.linker.linkJob(job.getId(), true)).isFalse();

		assertThat(linkedNames(job)).containsExactly("Java");
	}

	@Test
	void aTitleOfAnInactiveJobIsNotRead() {
		Job closed = saveJobTitled("T1", "Dev Java", null, false);

		assertThat(this.linker.linkJob(closed.getId(), false)).isFalse();
		assertThat(this.linker.linkPending(200, 10)).isZero();

		assertThat(linkedNames(closed)).isEmpty();
		assertThat(this.enrichmentRepository.count()).isZero();
	}

	@Test
	void aJobWithADescriptionIsStillReadByTheDescriptionAndNotByTheTitle() {
		Job job = saveJobTitled("T1", "Dev Python", "Stack Java", true);

		assertThat(this.linker.linkJob(job.getId(), false)).isTrue();

		assertThat(linkedNames(job)).containsExactly("Java");
	}

	@Test
	void aTitleDoesNotOverrideTechnologiesOfTheSource() {
		Job job = saveJobTitled("T1", "Dev Java", null, true);
		Technology python = this.technologyRepository.findByNameIgnoreCase("Python").orElseThrow();
		this.jobTechnologyRepository.save(new JobTechnology(job.getId(), python.getId()));

		assertThat(this.linker.linkJob(job.getId(), false)).isFalse();

		assertThat(linkedNames(job)).containsExactly("Python");
		assertThat(this.enrichmentRepository.count()).isZero();
	}

	@Test
	void thePassReadsTheTitleOfJobsWithoutDescriptionAndRespectsTheCapPerRun() {
		List<Job> jobs = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			jobs.add(saveJobTitled("J" + i, "Dev Java " + i, (i == 0) ? "" : null, true));
		}

		assertThat(this.linker.linkPending(2, 2)).isEqualTo(4);

		assertThat(this.enrichmentRepository.existsByJobIdAndMethod(jobs.get(5).getId(), EnrichmentMethod.TEXT))
			.isTrue();
		assertThat(this.enrichmentRepository.existsByJobIdAndMethod(jobs.get(1).getId(), EnrichmentMethod.TEXT))
			.isFalse();
		assertThat(this.linker.linkPending(2, 2)).isEqualTo(2);
		assertThat(this.linker.linkPending(2, 2)).isZero();
		assertThat(linkedNames(jobs.get(0))).containsExactly("Java");
	}

	@Test
	void aDescriptionOfOnlySpacesIsMarkedWithZeroAndLeavesTheQueue() {
		Job blank = saveJob("A3", "  \n ", true);

		assertThat(this.linker.linkPending(200, 10)).isZero();

		assertThat(this.enrichmentRepository.findByJobId(blank.getId())).singleElement()
			.satisfies((mark) -> assertThat(mark.getTechnologiesFound()).isZero());
		// nothing is left: the next pass finds an empty queue
		assertThat(this.jobRepository.findIdsWithoutTechnologies(EnrichmentMethod.TEXT, Long.MAX_VALUE,
				PageRequest.of(0, 10)))
			.isEmpty();
	}

	@Test
	void anInactiveJobIsNeverReadNotEvenByTheHook() {
		Job closed = saveJob("A1", "Vaga Java", false);

		assertThat(this.linker.linkJob(closed.getId(), false)).isFalse();
		assertThat(this.linker.linkJob(closed.getId(), true)).isFalse();
		assertThat(this.linker.linkPending(200, 10)).isZero();

		assertThat(linkedNames(closed)).isEmpty();
		assertThat(this.enrichmentRepository.count()).isZero();
	}

	@Test
	void aHostileDescriptionOfManyOpenTagsIsReadFast() {
		String openTags = "<a ".repeat(70_000);
		String openBreaks = "<br ".repeat(55_000);
		String openScripts = "<script ".repeat(30_000);
		// every opening has a closing sign, but far away: a real tag, dropped whole
		String farClosing = ("<a " + "x".repeat(600) + ">").repeat(50);
		Job open = saveJob("H1", "Java " + openTags, true);
		Job breaks = saveJob("H2", "Docker " + openBreaks, true);
		Job scripts = saveJob("H3", "Git " + openScripts, true);
		Job far = saveJob("H4", farClosing + " Kotlin", true);
		Job huge = saveJob("H5", "Python " + "x ".repeat(400_000) + " Docker", true);

		assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
			this.linker.linkJob(open.getId(), false);
			this.linker.linkJob(breaks.getId(), false);
			this.linker.linkJob(scripts.getId(), false);
			this.linker.linkJob(far.getId(), false);
			this.linker.linkJob(huge.getId(), false);
		});

		assertThat(linkedNames(open)).containsExactly("Java");
		assertThat(linkedNames(breaks)).containsExactly("Docker");
		assertThat(linkedNames(scripts)).containsExactly("Git");
		assertThat(linkedNames(far)).containsExactly("Kotlin");
		// the raw text is cut: what is past the limit is not read
		assertThat(linkedNames(huge)).containsExactly("Python");
		assertThat(this.enrichmentRepository.count()).isEqualTo(5);
	}

	@Test
	void manyOpenTagsFollowedByATagThatIsConvertedAreReadFast() {
		// The tags that become a line break, a list item or nothing (a script that never
		// closes) were once converted before the other tags were dropped, and took away
		// the
		// closing sign the open tags needed: the time grew with the square of the text
		List<Job> jobs = new ArrayList<>();
		for (String ending : List.of("<br>", "</p>", "<li>", "<script>", "<style>x")) {
			jobs.add(saveJob("E" + jobs.size(), "Java " + "<a ".repeat(70_000) + ending, true));
		}

		assertTimeoutPreemptively(Duration.ofSeconds(20),
				() -> jobs.forEach((job) -> this.linker.linkJob(job.getId(), false)));

		for (Job job : jobs) {
			assertThat(linkedNames(job)).containsExactly("Java");
		}
	}

	@Test
	void anAddressDoesNotJoinTheWordsAroundItAndKeepsWhatIsNextToIt() {
		assertThat(found("React https://x.com Native")).containsExactly("React");
		assertThat(found("React Native https://x.com")).containsExactlyInAnyOrder("React", "React Native");
		assertThat(found("Stack:Java,Docker;contato:rh@x.com")).containsExactlyInAnyOrder("Java", "Docker");
		assertThat(found("(Git) e (www.git.com)")).containsExactly("Git");
	}

	@Test
	void aLongLinkOrInlineImageIsDroppedWholeAndWhatIsInsideItIsNotAMention() {
		String longHref = "<a href=\"https://track.example/r?u=" + "x".repeat(700)
				+ "/python/react/docker/java\">Ver vaga</a>";
		String image = "<img src=\"data:image/png;base64," + "AAAA".repeat(200) + " python react docker java\">";

		assertThat(found("Vaga de suporte " + longHref)).isEmpty();
		assertThat(found("Vaga de suporte " + image)).isEmpty();
		assertThat(found(image + "<p>Stack: Git</p>" + longHref)).containsExactly("Git");
	}

	@Test
	void aDescriptionThatIsOnlyTagsIsMarkedWithZero() {
		// It is not empty for the queue (the query cannot read HTML), so it is marked and
		// leaves the queue
		Job job = saveJob("A1", "<p></p><br/>", true);

		assertThat(this.linker.linkJob(job.getId(), false)).isFalse();

		assertThat(this.enrichmentRepository.existsByJobIdAndMethod(job.getId(), EnrichmentMethod.TEXT)).isTrue();
	}

	@Test
	void aJobThatAlreadyHasTechnologiesFromTheSourceIsNotRead() {
		Job job = saveJob("A1", "Vaga Java com Docker", true);
		Technology python = this.technologyRepository.findByNameIgnoreCase("Python").orElseThrow();
		this.jobTechnologyRepository.save(new JobTechnology(job.getId(), python.getId()));

		assertThat(this.linker.linkJob(job.getId(), false)).isFalse();
		// force does not change that: the technologies of the source are the truth
		assertThat(this.linker.linkJob(job.getId(), true)).isFalse();

		assertThat(linkedNames(job)).containsExactly("Python");
		assertThat(this.enrichmentRepository.count()).isZero();
	}

	@Test
	void aMarkedJobIsNotReadAgainUnlessForced() {
		Job job = saveJob("A1", "Equipe e benefícios", true);
		this.linker.linkJob(job.getId(), false);
		// the text changes (what the detail does) and now cites a technology
		this.jobRepository.save(withDescription(job, "Equipe e Java"));

		assertThat(this.linker.linkJob(job.getId(), false)).isFalse();
		assertThat(linkedNames(job)).isEmpty();

		assertThat(this.linker.linkJob(job.getId(), true)).isTrue();
		assertThat(linkedNames(job)).containsExactly("Java");
		assertThat(this.enrichmentRepository.findByJobId(job.getId())).singleElement()
			.satisfies((mark) -> assertThat(mark.getTechnologiesFound()).isEqualTo(1));
	}

	@Test
	void aJobThatDoesNotExistIsIgnored() {
		assertThat(this.linker.linkJob(999_999L, false)).isFalse();
	}

	// ----- the pass over the jobs already saved

	@Test
	void thePassTakesOnlyActiveJobsWithoutTechnologyAndNoMark() {
		Job ready = saveJob("READY", "Java", true);
		Job noText = saveJobTitled("NO_TEXT", "Dev Docker", null, true);
		saveJob("CLOSED", "Java", false);
		Job withTechnology = saveJob("TECH", "Java", true);
		this.jobTechnologyRepository.save(new JobTechnology(withTechnology.getId(),
				this.technologyRepository.findByNameIgnoreCase("Git").orElseThrow().getId()));
		Job marked = saveJob("MARKED", "Java", true);
		this.enrichmentRepository
			.save(new JobEnrichment(marked.getId(), EnrichmentMethod.TEXT, 0, LocalDateTime.now(this.clock)));

		int linkedJobs = this.linker.linkPending(200, 10);

		// READY (description) and NO_TEXT (title) are read; MARKED was already
		assertThat(linkedJobs).isEqualTo(2);
		assertThat(linkedNames(ready)).containsExactly("Java");
		assertThat(linkedNames(noText)).containsExactly("Docker");
		assertThat(linkedNames(marked)).isEmpty();
		assertThat(this.enrichmentRepository.count()).isEqualTo(3);
	}

	@Test
	void thePassGoesInBlocksNewestFirstAndEnds() {
		List<Job> jobs = new ArrayList<>();
		for (int i = 0; i < 7; i++) {
			jobs.add(saveJob("J" + i, (i % 2 == 0) ? "Java" : "Sem nada", true));
		}

		// blocks of 3: 7 jobs = 3 blocks, the last one short; the pass ends by itself
		int linkedJobs = this.linker.linkPending(3, 100);

		assertThat(linkedJobs).isEqualTo(4);
		assertThat(this.enrichmentRepository.count()).isEqualTo(7);
		// second pass: nothing is left, even the jobs where nothing was found
		assertThat(this.linker.linkPending(3, 100)).isZero();
		assertThat(this.enrichmentRepository.count()).isEqualTo(7);
	}

	@Test
	void theCapOfBlocksLeavesTheRestForTheNextPass() {
		List<Job> jobs = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			jobs.add(saveJob("J" + i, "Java", true));
		}

		assertThat(this.linker.linkPending(2, 2)).isEqualTo(4);

		// the 4 newest were read; the 2 oldest wait
		assertThat(this.enrichmentRepository.existsByJobIdAndMethod(jobs.get(5).getId(), EnrichmentMethod.TEXT))
			.isTrue();
		assertThat(this.enrichmentRepository.existsByJobIdAndMethod(jobs.get(2).getId(), EnrichmentMethod.TEXT))
			.isTrue();
		assertThat(this.enrichmentRepository.existsByJobIdAndMethod(jobs.get(1).getId(), EnrichmentMethod.TEXT))
			.isFalse();
		assertThat(this.linker.linkPending(2, 2)).isEqualTo(2);
		assertThat(this.linker.linkPending(2, 2)).isZero();
	}

	// ----- a failure on one job

	@Test
	void aFailureOnOneJobIsLoggedRolledBackAndTheNextJobsAreRead() {
		JobEnrichmentRepository failing = mock(JobEnrichmentRepository.class);
		when(failing.save(any(JobEnrichment.class))).thenThrow(new IllegalStateException("boom"));
		DescriptionTechnologyLinker broken = new DescriptionTechnologyLinker(this.jobRepository,
				this.technologyRepository, this.jobTechnologyRepository, failing, this.transactions, this.clock);
		Job job = saveJob("A1", "Java", true);

		// does not throw
		assertThat(broken.linkJob(job.getId(), false)).isFalse();

		// the link written before the failure went back with the transaction
		assertThat(linkedNames(job)).isEmpty();
	}

	@Test
	void thePassSurvivesFailuresAndStillEnds() {
		JobEnrichmentRepository failing = mock(JobEnrichmentRepository.class);
		when(failing.save(any(JobEnrichment.class))).thenThrow(new IllegalStateException("boom"));
		DescriptionTechnologyLinker broken = new DescriptionTechnologyLinker(this.jobRepository,
				this.technologyRepository, this.jobTechnologyRepository, failing, this.transactions, this.clock);
		for (int i = 0; i < 5; i++) {
			saveJob("J" + i, "Java", true);
		}

		// no job gets a mark, yet the paging moves on and the pass does not loop
		assertThat(broken.linkPending(2, 100)).isZero();

		verify(failing, times(5)).save(any(JobEnrichment.class));
	}

	// ----- measurement with made-up descriptions

	@Test
	void measurementOfTenMadeUpDescriptionsWithARealisticTable() {
		Map<String, Set<String>> expected = new LinkedHashMap<>();
		expected.put(
				"Desenvolvedor(a) Back-end Java Jr | TAG. Requisitos: Java, Spring Boot, APIs REST, MySQL, "
						+ "Git, Docker, AWS e noções de Kotlin.",
				Set.of("Java", "Spring", "Spring Boot", "REST", "MySQL", "Git", "Docker", "AWS", "Kotlin"));
		expected.put("<h2>Front-end Jr</h2><ul><li>React e TypeScript</li><li>Git</li></ul>",
				Set.of("React", "TypeScript", "Git"));
		expected.put("Estágio em desenvolvimento .NET e C#, banco SQL Server.", Set.of(".NET", "C#", "SQL"));
		expected.put("Pessoa desenvolvedora NodeJS, PostgreSQL e k8s. Diferencial: Golang.",
				Set.of("Node.js", "PostgreSQL", "Kubernetes", "Go"));
		expected.put("Mobile com React Native e Kotlin", Set.of("React", "React Native", "Kotlin"));
		expected.put("Dev Python júnior, Docker e microserviços.", Set.of("Python", "Docker", "Microserviços"));
		expected.put("Atuar com JavaScript no Angular, consumindo REST.", Set.of("JavaScript", "Angular", "REST"));
		expected.put("Ótimo ambiente, VR, VA, plano de saúde e day off de aniversário.", Set.of());
		expected.put("Vaga de analista de suporte, atendimento a clientes, pacote Office.", Set.of());
		expected.put("Programação em C embarcado e Go para ferramentas internas.", Set.of());

		int withTechnologies = 0;
		int technologiesLinked = 0;
		int expectedTotal = 0;
		int index = 0;
		for (Map.Entry<String, Set<String>> entry : expected.entrySet()) {
			Job job = saveJob("M" + index++, entry.getKey(), true);
			this.linker.linkJob(job.getId(), false);
			List<String> names = linkedNames(job);
			assertThat(names).as(entry.getKey()).containsExactlyInAnyOrderElementsOf(entry.getValue());
			withTechnologies += names.isEmpty() ? 0 : 1;
			technologiesLinked += names.size();
			expectedTotal += entry.getValue().size();
		}

		assertThat(withTechnologies).isEqualTo(7);
		assertThat(technologiesLinked).isEqualTo(expectedTotal);
	}

	// ----- helpers

	/** Saves a job with this description, reads it and returns the names linked. */
	private List<String> found(String description) {
		Job job = saveJob("T" + this.sequence, description, true);
		this.linker.linkJob(job.getId(), false);
		return linkedNames(job);
	}

	/**
	 * Saves a job without description with this title, reads it and returns the names
	 * linked.
	 */
	private List<String> foundInTitle(String title) {
		Job job = saveJobTitled("X" + this.sequence, title, null, true);
		this.linker.linkJob(job.getId(), false);
		return linkedNames(job);
	}

	private List<String> linkedNames(Job job) {
		return this.jobTechnologyRepository.findByJobId(job.getId())
			.stream()
			.map((link) -> this.technologyRepository.findById(link.getTechnologyId()).orElseThrow().getName())
			.toList();
	}

	private Job saveJob(String externalId, String description, boolean active) {
		return saveJobTitled(externalId, "Title " + externalId, description, active);
	}

	private Job saveJobTitled(String externalId, String title, String description, boolean active) {
		this.sequence++;
		return this.jobRepository.save(Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId(externalId + "-" + this.sequence)
			.title(title)
			.description(description)
			.active(active)
			.syncedAt(LocalDateTime.of(2026, 12, 1, 0, 0))
			.build());
	}

	private Job withDescription(Job job, String description) {
		job.applyDetails(description, null, null, null, null);
		return job;
	}

}
