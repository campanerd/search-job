package br.com.searchjob.job.web;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.model.JobTechnology;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite::memory:")
@AutoConfigureMockMvc
class JobControllerTests {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 12, 0);

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JobRepository repository;

	@Autowired
	private JobTechnologyRepository jobTechnologyRepository;

	@Autowired
	private TechnologyRepository technologyRepository;

	private final List<Job.JobBuilder> pending = new ArrayList<>();

	private int sequence;

	@BeforeEach
	void cleanTablesBefore() {
		cleanTables();
	}

	// O banco em memória é compartilhado entre as classes de teste: filhos antes dos pais
	@AfterEach
	void cleanTables() {
		this.jobTechnologyRepository.deleteAll();
		this.repository.deleteAll();
		this.technologyRepository.deleteAll();
	}

	@Test
	void listsNothingWhenThereAreNoJobs() throws Exception {
		list("").andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(0))
			.andExpect(jsonPath("$.page").value(0))
			.andExpect(jsonPath("$.size").value(20))
			.andExpect(jsonPath("$.totalItems").value(0))
			.andExpect(jsonPath("$.totalPages").value(0));
	}

	@Test
	void returnsTheJobFieldsInTheList() throws Exception {
		this.repository.save(Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId("Zz99Yy88")
			.slug("dev-java-pleno")
			.title("Dev Java Pleno")
			.company("Empresa Exemplo")
			.platform("Plataforma X")
			.url("https://example.com/apply")
			.description("Descricao inventada")
			.level(Level.MID)
			.area(Area.BACKEND)
			.workMode(WorkMode.REMOTE)
			.contractType(ContractType.CLT)
			.city("Cidade")
			.state("SP")
			.salaryMin(5000)
			.salaryMax(7000)
			.publishedAt(NOW)
			.active(true)
			.syncedAt(NOW)
			.build());

		list("").andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].id").isNumber())
			.andExpect(jsonPath("$.items[0].source").value("MEU_PADRINHO"))
			.andExpect(jsonPath("$.items[0].externalId").value("Zz99Yy88"))
			.andExpect(jsonPath("$.items[0].title").value("Dev Java Pleno"))
			.andExpect(jsonPath("$.items[0].company").value("Empresa Exemplo"))
			.andExpect(jsonPath("$.items[0].level").value("MID"))
			.andExpect(jsonPath("$.items[0].area").value("BACKEND"))
			.andExpect(jsonPath("$.items[0].workMode").value("REMOTE"))
			.andExpect(jsonPath("$.items[0].contractType").value("CLT"))
			.andExpect(jsonPath("$.items[0].salaryMin").value(5000))
			.andExpect(jsonPath("$.items[0].active").value(true))
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.totalPages").value(1));
	}

	@Test
	void filtersByLevel() throws Exception {
		job("a1", "Vaga A").level(Level.JUNIOR);
		job("a2", "Vaga B").level(Level.SENIOR);
		job("a3", "Vaga C");
		saveAll();

		list("level=JUNIOR").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].title").value("Vaga A"));
	}

	@Test
	void filtersByArea() throws Exception {
		job("a1", "Vaga A").area(Area.QA);
		job("a2", "Vaga B").area(Area.FRONTEND);
		saveAll();

		list("area=FRONTEND").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].title").value("Vaga B"));
	}

	@Test
	void filtersByWorkMode() throws Exception {
		job("a1", "Vaga A").workMode(WorkMode.REMOTE);
		job("a2", "Vaga B").workMode(WorkMode.ONSITE);
		saveAll();

		list("workMode=ONSITE").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].title").value("Vaga B"));
	}

	@Test
	void filtersByContractType() throws Exception {
		job("a1", "Vaga A").contractType(ContractType.CLT);
		job("a2", "Vaga B").contractType(ContractType.PJ);
		saveAll();

		list("contractType=PJ").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].title").value("Vaga B"));
	}

	@Test
	void filtersByPartOfTheTitleIgnoringCase() throws Exception {
		job("a1", "Desenvolvedor Java Pleno");
		job("a2", "Analista de QA");
		job("a3", "Estagio JAVA");
		saveAll();

		list("title=java").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(2))
			.andExpect(jsonPath("$.items[0].title").value("Desenvolvedor Java Pleno"))
			.andExpect(jsonPath("$.items[1].title").value("Estagio JAVA"));
	}

	@Test
	void treatsPercentAndUnderscoreInTheTitleAsPlainText() throws Exception {
		job("a1", "Vaga 100% remota");
		job("a2", "Vaga 1000 remota");
		job("a3", "Vaga dev_ops");
		job("a4", "Vaga devXops");
		saveAll();

		list("title=100%25").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].title").value("Vaga 100% remota"));
		list("title=dev_ops").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].title").value("Vaga dev_ops"));
	}

	@Test
	void ignoresABlankTitle() throws Exception {
		job("a1", "Vaga A");
		job("a2", "Vaga B");
		saveAll();

		list("title=%20%20").andExpect(status().isOk()).andExpect(jsonPath("$.totalItems").value(2));
	}

	@Test
	void combinesTheFilters() throws Exception {
		job("a1", "Dev Java").level(Level.JUNIOR).area(Area.BACKEND).workMode(WorkMode.REMOTE);
		job("a2", "Dev Java").level(Level.SENIOR).area(Area.BACKEND).workMode(WorkMode.REMOTE);
		job("a3", "Dev Java").level(Level.JUNIOR).area(Area.BACKEND).workMode(WorkMode.ONSITE);
		job("a4", "Dev Python").level(Level.JUNIOR).area(Area.BACKEND).workMode(WorkMode.REMOTE);
		job("a5", "Dev Java").level(Level.JUNIOR).area(Area.BACKEND).workMode(WorkMode.REMOTE).active(false);
		saveAll();

		list("level=JUNIOR&area=BACKEND&workMode=REMOTE&title=java").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].externalId").value("a1"));
	}

	@Test
	void listsOnlyActiveJobsByDefault() throws Exception {
		job("a1", "Vaga ativa");
		job("a2", "Vaga encerrada").active(false);
		saveAll();

		list("").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].title").value("Vaga ativa"));
		list("active=true").andExpect(status().isOk()).andExpect(jsonPath("$.totalItems").value(1));
	}

	@Test
	void listsOnlyTheClosedJobsWhenActiveIsFalse() throws Exception {
		job("a1", "Vaga ativa");
		job("a2", "Vaga encerrada").active(false);
		saveAll();

		list("active=false").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].title").value("Vaga encerrada"))
			.andExpect(jsonPath("$.items[0].active").value(false));
	}

	@Test
	void ordersByPublishedAtDescendingWithNullsLastAndThenByIdDescending() throws Exception {
		job("old", "Antiga").publishedAt(NOW.minusDays(10));
		job("nodate1", "Sem data 1").publishedAt(null);
		job("new", "Nova").publishedAt(NOW);
		job("same1", "Mesma data 1").publishedAt(NOW.minusDays(5));
		job("same2", "Mesma data 2").publishedAt(NOW.minusDays(5));
		job("nodate2", "Sem data 2").publishedAt(null);
		saveAll();

		list("").andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(6))
			.andExpect(jsonPath("$.items[0].externalId").value("new"))
			.andExpect(jsonPath("$.items[1].externalId").value("same2"))
			.andExpect(jsonPath("$.items[2].externalId").value("same1"))
			.andExpect(jsonPath("$.items[3].externalId").value("old"))
			.andExpect(jsonPath("$.items[4].externalId").value("nodate2"))
			.andExpect(jsonPath("$.items[5].externalId").value("nodate1"));
	}

	@Test
	void paginatesWithTotals() throws Exception {
		for (int i = 1; i <= 5; i++) {
			job("p" + i, "Vaga " + i).publishedAt(NOW.minusDays(i));
		}
		saveAll();

		list("page=0&size=2").andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(2))
			.andExpect(jsonPath("$.items[0].externalId").value("p1"))
			.andExpect(jsonPath("$.items[1].externalId").value("p2"))
			.andExpect(jsonPath("$.page").value(0))
			.andExpect(jsonPath("$.size").value(2))
			.andExpect(jsonPath("$.totalItems").value(5))
			.andExpect(jsonPath("$.totalPages").value(3));
		list("page=2&size=2").andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].externalId").value("p5"))
			.andExpect(jsonPath("$.page").value(2));
		list("page=3&size=2").andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(0))
			.andExpect(jsonPath("$.totalItems").value(5));
	}

	@Test
	void acceptsTheMaximumPageSize() throws Exception {
		list("size=100").andExpect(status().isOk()).andExpect(jsonPath("$.size").value(100));
		list("size=1").andExpect(status().isOk()).andExpect(jsonPath("$.size").value(1));
	}

	@Test
	void rejectsSizeOutsideTheLimits() throws Exception {
		list("size=101").andExpect(status().isBadRequest());
		list("size=0").andExpect(status().isBadRequest());
		list("size=-5").andExpect(status().isBadRequest());
	}

	@Test
	void rejectsANegativePage() throws Exception {
		list("page=-1").andExpect(status().isBadRequest());
	}

	@Test
	void rejectsNonNumericPaginationAndInvalidBoolean() throws Exception {
		list("page=abc").andExpect(status().isBadRequest());
		list("size=abc").andExpect(status().isBadRequest());
		list("active=maybe").andExpect(status().isBadRequest());
	}

	@Test
	void rejectsAnInvalidEnumValue() throws Exception {
		list("level=BOSS").andExpect(status().isBadRequest());
		list("area=COOKING").andExpect(status().isBadRequest());
		list("workMode=BEACH").andExpect(status().isBadRequest());
		list("contractType=VOLUNTEER").andExpect(status().isBadRequest());
	}

	@Test
	void returnsTheDetailWithTechnologiesSortedByNameIgnoringCaseAndTheSiteLink() throws Exception {
		Job job = this.repository
			.save(job("Ab12Cd34", "Dev Java Pleno").slug("dev-java-pleno").description("Descricao inventada").build());
		Job other = this.repository.save(job("Ef56Gh78", "Outra vaga").build());
		link(job, "spring");
		link(job, "Docker");
		link(job, "Java");
		link(other, "Kotlin");

		this.mockMvc.perform(get("/jobs/{id}", job.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(job.getId()))
			.andExpect(jsonPath("$.title").value("Dev Java Pleno"))
			.andExpect(jsonPath("$.description").value("Descricao inventada"))
			.andExpect(jsonPath("$.externalId").value("Ab12Cd34"))
			.andExpect(jsonPath("$.technologies.length()").value(3))
			.andExpect(jsonPath("$.technologies[0]").value("Docker"))
			.andExpect(jsonPath("$.technologies[1]").value("Java"))
			.andExpect(jsonPath("$.technologies[2]").value("spring"))
			.andExpect(jsonPath("$.siteLink").value("https://meupadrinho.com.br/vaga/Ab12Cd34-dev-java-pleno"));
	}

	@Test
	void returnsTheDetailWithoutTechnologiesAndWithoutSiteLinkWhenThereIsNoSlug() throws Exception {
		Job job = this.repository.save(job("Ab12Cd34", "Vaga sem slug").slug(null).build());

		this.mockMvc.perform(get("/jobs/{id}", job.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.technologies.length()").value(0))
			.andExpect(jsonPath("$.siteLink").doesNotExist());
	}

	@Test
	void returnsTheDetailOfAClosedJob() throws Exception {
		Job job = this.repository.save(job("Ab12Cd34", "Vaga encerrada").active(false).build());

		this.mockMvc.perform(get("/jobs/{id}", job.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.active").value(false));
	}

	@Test
	void returns404ForAnUnknownJob() throws Exception {
		this.mockMvc.perform(get("/jobs/{id}", 999999)).andExpect(status().isNotFound());
	}

	@Test
	void returns400ForANonNumericId() throws Exception {
		this.mockMvc.perform(get("/jobs/abc")).andExpect(status().isBadRequest());
	}

	@Test
	void documentsTheJobApisInTheSwagger() throws Exception {
		this.mockMvc.perform(get("/v3/api-docs"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.paths['/jobs'].get.summary").value("List jobs"))
			.andExpect(jsonPath("$.paths['/jobs'].get.tags[0]").value("Jobs"))
			.andExpect(jsonPath("$.paths['/jobs/{id}'].get.summary").value("Get job by id"));
	}

	private ResultActions list(String query) throws Exception {
		// URI pronta: o texto da consulta já vem codificado (ex.: %25 = %) e não deve ser
		// codificado de novo
		return this.mockMvc.perform(get(URI.create("/jobs" + (query.isEmpty() ? "" : "?" + query))));
	}

	// Vaga ativa, sem filtros preenchidos; o externalId é único para a fonte
	private Job.JobBuilder job(String externalId, String title) {
		this.sequence++;
		Job.JobBuilder builder = Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId(externalId)
			.slug("slug-" + this.sequence)
			.title(title)
			.publishedAt(NOW.minusMinutes(this.sequence))
			.active(true)
			.syncedAt(NOW);
		this.pending.add(builder);
		return builder;
	}

	// Grava as vagas montadas por job(...) na ordem em que foram criadas (ids crescentes)
	private void saveAll() {
		this.pending.forEach((builder) -> this.repository.save(builder.build()));
		this.pending.clear();
	}

	private void link(Job job, String technologyName) {
		Technology technology = this.technologyRepository.findByNameIgnoreCase(technologyName)
			.orElseGet(() -> this.technologyRepository.save(new Technology(technologyName)));
		this.jobTechnologyRepository.save(new JobTechnology(job.getId(), technology.getId()));
	}

}
