package br.com.searchjob.profile.web;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.model.JobTechnology;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.Requirement;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.model.ProfileTechnology;
import br.com.searchjob.profile.repository.ProfileRepository;
import br.com.searchjob.profile.repository.ProfileTechnologyRepository;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserRepository;
import br.com.searchjob.support.LoggedInMockMvcConfiguration;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ProfileJobControllerTests {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 12, 0);

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ProfileRepository profileRepository;

	@Autowired
	private ProfileTechnologyRepository profileTechnologyRepository;

	@Autowired
	private JobRepository jobRepository;

	@Autowired
	private JobTechnologyRepository jobTechnologyRepository;

	@Autowired
	private TechnologyRepository technologyRepository;

	@Autowired
	private UserRepository userRepository;

	private long userId;

	private int sequence;

	@BeforeEach
	void cleanTablesAndCreateUser() {
		cleanTables();
		this.userId = this.userRepository.save(new User("Davi")).getId();
		LoggedInMockMvcConfiguration.loginAs(this.userId);
	}

	// O banco é compartilhado entre as classes de teste do mesmo contexto: filhos antes
	// dos pais
	@AfterEach
	void cleanTables() {
		this.profileTechnologyRepository.deleteAll();
		this.profileRepository.deleteAll();
		this.jobTechnologyRepository.deleteAll();
		this.jobRepository.deleteAll();
		this.technologyRepository.deleteAll();
		this.userRepository.deleteAll();
	}

	// ---- erros e paginação

	@Test
	void returns404ForAProfileOfAnotherUser() throws Exception {
		long otherUser = this.userRepository.save(new User("Bia")).getId();
		long otherProfile = this.profileRepository
			.save(new Profile(otherUser, "Bia Java", null, null, null, null, null, null, null))
			.getId();

		search(otherProfile, "").andExpect(status().isNotFound());
	}

	@Test
	void returns404WhenTheProfileDoesNotExist() throws Exception {
		search(999999L, "").andExpect(status().isNotFound());
	}

	@Test
	void returns400ForInvalidPageAndSize() throws Exception {
		long profileId = profile(null, null, null, null, null, null, null);
		search(profileId, "?size=101").andExpect(status().isBadRequest());
		search(profileId, "?size=0").andExpect(status().isBadRequest());
		search(profileId, "?page=-1").andExpect(status().isBadRequest());
		search(profileId, "?size=100").andExpect(status().isOk());
	}

	@Test
	void profileWithoutFiltersOrTechnologiesReturnsAllActiveJobsAndNoInactiveOnes() throws Exception {
		long profileId = profile(null, null, null, null, null, null, null);
		job("Active one").save();
		job("Active two").save();
		job("Closed").active(false).save();

		ResultActions result = search(profileId, "").andExpect(status().isOk())
			.andExpect(jsonPath("$.page").value(0))
			.andExpect(jsonPath("$.size").value(20))
			.andExpect(jsonPath("$.totalItems").value(2))
			.andExpect(jsonPath("$.totalPages").value(1))
			.andExpect(jsonPath("$.items[0].score").value(0))
			.andExpect(jsonPath("$.items[0].technologiesKnown").value(false))
			.andExpect(jsonPath("$.items[0].unknownFields.length()").value(0))
			.andExpect(jsonPath("$.items[0].duplicates").value(0))
			.andExpect(jsonPath("$.items[0].duplicateJobIds.length()").value(0));
		assertThat(titles(result)).containsExactlyInAnyOrder("Active one", "Active two");
	}

	@Test
	void returnsTheJobAndTheSiteLink() throws Exception {
		long profileId = profile(null, null, null, null, null, null, null);
		Job saved = job("Java Developer").slug("java-developer").externalId("AbCd1234").save();

		search(profileId, "").andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].job.id").value(saved.getId()))
			.andExpect(jsonPath("$.items[0].job.title").value("Java Developer"))
			.andExpect(
					jsonPath("$.items[0].siteLink").value("https://meupadrinho.com.br/vaga/AbCd1234-java-developer"));
	}

	@Test
	void paginatesTheResult() throws Exception {
		long profileId = profile(null, null, null, null, null, null, null);
		for (int i = 1; i <= 5; i++) {
			job("Job " + i).publishedAt(NOW.minusDays(i)).save();
		}

		search(profileId, "?page=0&size=2").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(5))
			.andExpect(jsonPath("$.totalPages").value(3))
			.andExpect(jsonPath("$.items.length()").value(2))
			.andExpect(jsonPath("$.items[0].job.title").value("Job 1"));
		search(profileId, "?page=2&size=2").andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].job.title").value("Job 5"));
		search(profileId, "?page=3&size=2").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(5))
			.andExpect(jsonPath("$.items.length()").value(0));
	}

	// ---- filtros de atributo

	@Test
	void levelFilterDropsOtherLevelsAndKeepsJobsWithoutLevel() throws Exception {
		long profileId = profile(Level.JUNIOR, null, null, null, null, null, null);
		job("Junior").level(Level.JUNIOR).save();
		job("Senior").level(Level.SENIOR).save();
		job("Unknown level").save();

		ResultActions result = search(profileId, "").andExpect(status().isOk());
		assertThat(titles(result)).containsExactlyInAnyOrder("Junior", "Unknown level");
		assertThat(unknownFieldsOf(result, "Unknown level")).containsExactly("level");
		assertThat(unknownFieldsOf(result, "Junior")).isEmpty();
	}

	@Test
	void areaFilterDropsOtherAreasAndKeepsJobsWithoutArea() throws Exception {
		long profileId = profile(null, Area.BACKEND, null, null, null, null, null);
		job("Backend").area(Area.BACKEND).save();
		job("Frontend").area(Area.FRONTEND).save();
		job("Unknown area").save();

		ResultActions result = search(profileId, "").andExpect(status().isOk());
		assertThat(titles(result)).containsExactlyInAnyOrder("Backend", "Unknown area");
		assertThat(unknownFieldsOf(result, "Unknown area")).containsExactly("area");
	}

	@Test
	void workModeFilterDropsOtherModesAndKeepsJobsWithoutMode() throws Exception {
		long profileId = profile(null, null, WorkMode.REMOTE, null, null, null, null);
		job("Remote").workMode(WorkMode.REMOTE).save();
		job("Onsite").workMode(WorkMode.ONSITE).save();
		job("Unknown mode").save();

		ResultActions result = search(profileId, "").andExpect(status().isOk());
		assertThat(titles(result)).containsExactlyInAnyOrder("Remote", "Unknown mode");
		assertThat(unknownFieldsOf(result, "Unknown mode")).containsExactly("workMode");
	}

	@Test
	void contractTypeFilterDropsOtherContractsAndKeepsJobsWithoutContract() throws Exception {
		long profileId = profile(null, null, null, ContractType.CLT, null, null, null);
		job("Clt").contractType(ContractType.CLT).save();
		job("Pj").contractType(ContractType.PJ).save();
		job("Unknown contract").save();

		ResultActions result = search(profileId, "").andExpect(status().isOk());
		assertThat(titles(result)).containsExactlyInAnyOrder("Clt", "Unknown contract");
		assertThat(unknownFieldsOf(result, "Unknown contract")).containsExactly("contractType");
	}

	@Test
	void cityAndStateFiltersIgnoreCaseAndKeepJobsWithoutThem() throws Exception {
		long profileId = profile(null, null, null, null, "Campinas", "sp", null);
		job("Same place").city("CAMPINAS").state("SP").save();
		job("Other city").city("Santos").state("SP").save();
		job("Other state").city("Campinas").state("MG").save();
		job("Unknown place").save();

		ResultActions result = search(profileId, "").andExpect(status().isOk());
		assertThat(titles(result)).containsExactlyInAnyOrder("Same place", "Unknown place");
		assertThat(unknownFieldsOf(result, "Unknown place")).containsExactly("city", "state");
		assertThat(unknownFieldsOf(result, "Same place")).isEmpty();
	}

	@Test
	void minSalaryDropsJobsPayingLessUsingTheMaximumWhenThereIsOne() throws Exception {
		long profileId = profile(null, null, null, null, null, null, 5000);
		job("Low").salaryMin(2000).salaryMax(4000).save();
		job("Wide range").salaryMin(2000).salaryMax(9000).save();
		job("Only min low").salaryMin(3000).save();
		job("Only min enough").salaryMin(5000).save();
		job("No salary").save();

		ResultActions result = search(profileId, "").andExpect(status().isOk());
		assertThat(titles(result)).containsExactlyInAnyOrder("Wide range", "Only min enough", "No salary");
		assertThat(unknownFieldsOf(result, "No salary")).containsExactly("salary");
		assertThat(unknownFieldsOf(result, "Wide range")).isEmpty();
	}

	@Test
	void allFiltersCombine() throws Exception {
		long profileId = profile(Level.JUNIOR, Area.BACKEND, WorkMode.REMOTE, ContractType.CLT, null, null, null);
		job("Perfect").level(Level.JUNIOR)
			.area(Area.BACKEND)
			.workMode(WorkMode.REMOTE)
			.contractType(ContractType.CLT)
			.save();
		job("Wrong mode").level(Level.JUNIOR)
			.area(Area.BACKEND)
			.workMode(WorkMode.HYBRID)
			.contractType(ContractType.CLT)
			.save();

		ResultActions result = search(profileId, "").andExpect(status().isOk());
		assertThat(titles(result)).containsExactly("Perfect");
	}

	// ---- tecnologias

	@Test
	void requiredDropsJobsWithKnownTechnologiesThatLackIt() throws Exception {
		long profileId = profile(null, null, null, null, null, null, null);
		long java = technology("Java");
		long php = technology("PHP");
		requirement(profileId, java, Requirement.REQUIRED, 1);
		withTechnologies(job("Has java").save(), java, php);
		withTechnologies(job("Only php").save(), php);

		ResultActions result = search(profileId, "").andExpect(status().isOk());
		assertThat(titles(result)).containsExactly("Has java");
		result.andExpect(jsonPath("$.items[0].technologiesKnown").value(true))
			.andExpect(jsonPath("$.items[0].matchedRequired[0]").value("Java"));
	}

	@Test
	void requiredKeepsJobsWithoutAnyKnownTechnologyAsUnknown() throws Exception {
		long profileId = profile(null, null, null, null, null, null, null);
		long java = technology("Java");
		requirement(profileId, java, Requirement.REQUIRED, 1);
		job("No technologies yet").save();

		search(profileId, "").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].job.title").value("No technologies yet"))
			.andExpect(jsonPath("$.items[0].technologiesKnown").value(false))
			.andExpect(jsonPath("$.items[0].score").value(0))
			.andExpect(jsonPath("$.items[0].matchedRequired.length()").value(0));
	}

	@Test
	void avoidDropsJobsThatHaveTheTechnology() throws Exception {
		long profileId = profile(null, null, null, null, null, null, null);
		long java = technology("Java");
		long php = technology("PHP");
		requirement(profileId, php, Requirement.AVOID, 1);
		withTechnologies(job("Java only").save(), java);
		withTechnologies(job("Java and php").save(), java, php);
		job("Unknown technologies").save();

		ResultActions result = search(profileId, "").andExpect(status().isOk());
		assertThat(titles(result)).containsExactlyInAnyOrder("Java only", "Unknown technologies");
	}

	@Test
	void preferredAddsTheWeightOfEachTechnologyTheJobHas() throws Exception {
		long profileId = profile(null, null, null, null, null, null, null);
		long spring = technology("Spring");
		long docker = technology("docker");
		long kafka = technology("Kafka");
		requirement(profileId, spring, Requirement.PREFERRED, 5);
		requirement(profileId, docker, Requirement.PREFERRED, 3);
		requirement(profileId, kafka, Requirement.PREFERRED, 8);
		long other = technology("Other");
		withTechnologies(job("Spring and docker").save(), spring, docker, other);
		withTechnologies(job("Only other").save(), other);

		search(profileId, "").andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].job.title").value("Spring and docker"))
			.andExpect(jsonPath("$.items[0].score").value(8))
			.andExpect(jsonPath("$.items[0].matchedPreferred.length()").value(2))
			.andExpect(jsonPath("$.items[0].matchedPreferred[0]").value("docker"))
			.andExpect(jsonPath("$.items[0].matchedPreferred[1]").value("Spring"))
			.andExpect(jsonPath("$.items[1].job.title").value("Only other"))
			.andExpect(jsonPath("$.items[1].score").value(0))
			.andExpect(jsonPath("$.items[1].technologiesKnown").value(true))
			.andExpect(jsonPath("$.items[1].matchedPreferred.length()").value(0));
	}

	// ---- ordem

	@Test
	void ordersByScoreThenKnownTechnologiesThenPublicationDateThenId() throws Exception {
		long profileId = profile(null, null, null, null, null, null, null);
		long spring = technology("Spring");
		long other = technology("Other");
		requirement(profileId, spring, Requirement.PREFERRED, 5);

		withTechnologies(job("A score 5 older").publishedAt(NOW.minusDays(30)).save(), spring);
		withTechnologies(job("B score 5 newer").publishedAt(NOW.minusDays(10)).save(), spring);
		withTechnologies(job("D score 0 known").publishedAt(NOW.minusDays(5)).save(), other);
		job("E score 0 unknown newest").publishedAt(NOW.minusDays(1)).save();
		withTechnologies(job("F known no date first saved").save(), other);
		withTechnologies(job("G known no date saved later").save(), other);

		ResultActions result = search(profileId, "").andExpect(status().isOk());
		assertThat(titles(result)).containsExactly("B score 5 newer", "A score 5 older", "D score 0 known",
				"G known no date saved later", "F known no date first saved", "E score 0 unknown newest");
	}

	@Test
	void sortScoreIsTheDefaultOrder() throws Exception {
		long profileId = profile(null, null, null, null, null, null, null);
		long spring = technology("Spring");
		requirement(profileId, spring, Requirement.PREFERRED, 5);
		withTechnologies(job("Older with points").publishedAt(NOW.minusDays(30)).save(), spring);
		job("Newest without points").publishedAt(NOW.minusDays(1)).save();

		for (String query : List.of("", "?sort=SCORE")) {
			ResultActions result = search(profileId, query).andExpect(status().isOk());
			assertThat(titles(result)).containsExactly("Older with points", "Newest without points");
		}
	}

	@Test
	void sortNewestOrdersByPublicationDateThenScoreThenId() throws Exception {
		long profileId = profile(null, null, null, null, null, null, null);
		long spring = technology("Spring");
		requirement(profileId, spring, Requirement.PREFERRED, 5);
		withTechnologies(job("No date with points").save(), spring);
		job("No date first saved").save();
		job("No date saved later").save();
		withTechnologies(job("Oldest with points").publishedAt(NOW.minusDays(30)).save(), spring);
		withTechnologies(job("Same day with points").publishedAt(NOW.minusDays(5)).save(), spring);
		job("Same day without points").publishedAt(NOW.minusDays(5)).save();
		job("Newest").publishedAt(NOW.minusDays(1)).save();

		ResultActions result = search(profileId, "?sort=NEWEST").andExpect(status().isOk());
		assertThat(titles(result)).containsExactly("Newest", "Same day with points", "Same day without points",
				"Oldest with points", "No date with points", "No date saved later", "No date first saved");
		ResultActions secondPage = search(profileId, "?sort=NEWEST&page=1&size=3").andExpect(status().isOk());
		assertThat(titles(secondPage)).containsExactly("Oldest with points", "No date with points",
				"No date saved later");
	}

	@Test
	void returns400ForAnUnknownSort() throws Exception {
		long profileId = profile(null, null, null, null, null, null, null);
		search(profileId, "?sort=OLDEST").andExpect(status().isBadRequest());
	}

	// ---- agrupamento

	@Test
	void groupsRepeatedJobsKeepingTheBestOne() throws Exception {
		long profileId = profile(null, null, null, null, null, null, null);
		long spring = technology("Spring");
		requirement(profileId, spring, Requirement.PREFERRED, 3);
		Job best = job("Java Developer").company("Acme").publishedAt(NOW.minusDays(20)).save();
		withTechnologies(best, spring);
		Job newerWithoutPoints = job("  java developer ").company(" ACME").publishedAt(NOW.minusDays(1)).save();
		job("Java Developer").company("Other Company").save();

		ResultActions result = search(profileId, "").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(2));
		assertThat(titles(result)).containsExactly("Java Developer", "Java Developer");
		result.andExpect(jsonPath("$.items[0].job.id").value(best.getId()))
			.andExpect(jsonPath("$.items[0].score").value(3))
			.andExpect(jsonPath("$.items[0].duplicates").value(1))
			.andExpect(jsonPath("$.items[0].duplicateJobIds[0]").value(newerWithoutPoints.getId()))
			.andExpect(jsonPath("$.items[1].duplicates").value(0));
	}

	@Test
	void sortNewestKeepsTheBestJobOfTheGroupAndPlacesTheGroupByItsDate() throws Exception {
		long profileId = profile(null, null, null, null, null, null, null);
		long spring = technology("Spring");
		requirement(profileId, spring, Requirement.PREFERRED, 3);
		Job best = job("Java Developer").company("Acme").publishedAt(NOW.minusDays(20)).save();
		withTechnologies(best, spring);
		Job newerWithoutPoints = job("Java Developer").company("Acme").publishedAt(NOW.minusDays(1)).save();
		Job between = job("Other job").company("Acme").publishedAt(NOW.minusDays(10)).save();

		search(profileId, "?sort=NEWEST").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(2))
			.andExpect(jsonPath("$.items[0].job.id").value(between.getId()))
			.andExpect(jsonPath("$.items[1].job.id").value(best.getId()))
			.andExpect(jsonPath("$.items[1].duplicateJobIds[0]").value(newerWithoutPoints.getId()));
	}

	@Test
	void doesNotGroupJobsWithoutCompany() throws Exception {
		long profileId = profile(null, null, null, null, null, null, null);
		job("Same title").save();
		job("Same title").save();

		search(profileId, "").andExpect(status().isOk()).andExpect(jsonPath("$.totalItems").value(2));
	}

	@Test
	void aDuplicateDroppedByTheProfileIsNotCounted() throws Exception {
		long profileId = profile(Level.JUNIOR, null, null, null, null, null, null);
		job("Same job").company("Acme").level(Level.JUNIOR).save();
		job("Same job").company("Acme").level(Level.SENIOR).save();

		search(profileId, "").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].duplicates").value(0));
	}

	// ---- mais de 500 candidatas (bloco do IN)

	@Test
	void handlesMoreThan500CandidatesLoadingTechnologiesInBlocks() throws Exception {
		long profileId = profile(null, null, null, null, null, null, null);
		long spring = technology("Spring");
		requirement(profileId, spring, Requirement.PREFERRED, 2);
		List<Job> saved = new ArrayList<>();
		for (int i = 0; i < 1100; i++) {
			saved.add(job("Bulk " + i).publishedAt(NOW.minusMinutes(i)).build());
		}
		List<Job> jobs = this.jobRepository.saveAll(saved);
		// só a última salva (a mais antiga) tem a tecnologia, e ainda assim vai para o
		// topo
		Job last = jobs.get(jobs.size() - 1);
		this.jobTechnologyRepository.save(new JobTechnology(last.getId(), spring));

		search(profileId, "?size=100").andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1100))
			.andExpect(jsonPath("$.totalPages").value(11))
			.andExpect(jsonPath("$.items.length()").value(100))
			.andExpect(jsonPath("$.items[0].job.id").value(last.getId()))
			.andExpect(jsonPath("$.items[0].score").value(2))
			.andExpect(jsonPath("$.items[0].technologiesKnown").value(true));
	}

	// ---- auxiliares

	private ResultActions search(long profileId, String query) throws Exception {
		return this.mockMvc.perform(get("/profiles/" + profileId + "/jobs" + query));
	}

	private static List<String> titles(ResultActions result) throws Exception {
		return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.items[*].job.title");
	}

	private static List<String> unknownFieldsOf(ResultActions result, String title) throws Exception {
		return JsonPath.read(result.andReturn().getResponse().getContentAsString(),
				"$.items[?(@.job.title == '" + title + "')].unknownFields[*]");
	}

	private long profile(Level level, Area area, WorkMode workMode, ContractType contractType, String city,
			String state, Integer minSalary) {
		return this.profileRepository
			.save(new Profile(this.userId, "Profile", level, area, workMode, contractType, city, state, minSalary))
			.getId();
	}

	private long technology(String name) {
		return this.technologyRepository.save(new Technology(name)).getId();
	}

	private void requirement(long profileId, long technologyId, Requirement requirement, int weight) {
		this.profileTechnologyRepository.save(new ProfileTechnology(profileId, technologyId, requirement, weight));
	}

	private void withTechnologies(Job job, long... technologyIds) {
		for (long technologyId : technologyIds) {
			this.jobTechnologyRepository.save(new JobTechnology(job.getId(), technologyId));
		}
	}

	// Vaga ativa com valores padrão; o save() grava (build() só monta, para gravar em
	// lote)
	private JobSetup job(String title) {
		return new JobSetup(title);
	}

	private final class JobSetup {

		private final Job.JobBuilder builder;

		private JobSetup(String title) {
			this.builder = Job.builder()
				.source(Source.MEU_PADRINHO)
				.externalId("ext-" + (++ProfileJobControllerTests.this.sequence))
				.title(title)
				.active(true)
				.syncedAt(NOW);
		}

		JobSetup slug(String slug) {
			this.builder.slug(slug);
			return this;
		}

		JobSetup externalId(String externalId) {
			this.builder.externalId(externalId);
			return this;
		}

		JobSetup company(String company) {
			this.builder.company(company);
			return this;
		}

		JobSetup level(Level level) {
			this.builder.level(level);
			return this;
		}

		JobSetup area(Area area) {
			this.builder.area(area);
			return this;
		}

		JobSetup workMode(WorkMode workMode) {
			this.builder.workMode(workMode);
			return this;
		}

		JobSetup contractType(ContractType contractType) {
			this.builder.contractType(contractType);
			return this;
		}

		JobSetup city(String city) {
			this.builder.city(city);
			return this;
		}

		JobSetup state(String state) {
			this.builder.state(state);
			return this;
		}

		JobSetup salaryMin(Integer salaryMin) {
			this.builder.salaryMin(salaryMin);
			return this;
		}

		JobSetup salaryMax(Integer salaryMax) {
			this.builder.salaryMax(salaryMax);
			return this;
		}

		JobSetup publishedAt(LocalDateTime publishedAt) {
			this.builder.publishedAt(publishedAt);
			return this;
		}

		JobSetup active(boolean active) {
			this.builder.active(active);
			return this;
		}

		Job build() {
			return this.builder.build();
		}

		Job save() {
			return ProfileJobControllerTests.this.jobRepository.save(build());
		}

	}

}
