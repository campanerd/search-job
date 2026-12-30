package br.com.searchjob.jobapplication.web;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.jobapplication.repository.JobApplicationRepository;
import br.com.searchjob.profile.repository.ProfileRepository;
import br.com.searchjob.profile.repository.ProfileTechnologyRepository;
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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class JobApplicationControllerTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JobApplicationRepository repository;

	@Autowired
	private JobRepository jobRepository;

	@Autowired
	private JobTechnologyRepository jobTechnologyRepository;

	@Autowired
	private ProfileRepository profileRepository;

	@Autowired
	private ProfileTechnologyRepository profileTechnologyRepository;

	@Autowired
	private TechnologyRepository technologyRepository;

	@Autowired
	private UserRepository userRepository;

	private long userId;

	private long jobId;

	@BeforeEach
	void cleanTablesAndCreateUserAndJob() throws Exception {
		cleanTables();
		this.userId = createUser("Davi");
		this.jobId = createJob("ext-1", "Java Developer", "Acme");
	}

	// Deixa as tabelas vazias para as outras classes de teste (o banco é
	// compartilhado entre elas): filhos antes dos pais
	@AfterEach
	void cleanTables() {
		this.repository.deleteAll();
		this.profileTechnologyRepository.deleteAll();
		this.profileRepository.deleteAll();
		this.jobTechnologyRepository.deleteAll();
		this.jobRepository.deleteAll();
		this.technologyRepository.deleteAll();
		this.userRepository.deleteAll();
	}

	@Test
	void createsTheApplicationAndReturnsTheItemWithTheJobTitleAndCompany() throws Exception {
		save(this.userId, this.jobId, "SAVED", "Look at it later").andExpect(status().isOk())
			.andExpect(jsonPath("$.jobId").value(this.jobId))
			.andExpect(jsonPath("$.jobTitle").value("Java Developer"))
			.andExpect(jsonPath("$.company").value("Acme"))
			.andExpect(jsonPath("$.status").value("SAVED"))
			.andExpect(jsonPath("$.notes").value("Look at it later"))
			.andExpect(jsonPath("$.appliedAt").doesNotExist())
			.andExpect(jsonPath("$.updatedAt").isString());

		assertThat(this.repository.count()).isEqualTo(1);
		this.mockMvc.perform(get("/users/me/applications").with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].jobId").value(this.jobId))
			.andExpect(jsonPath("$[0].jobTitle").value("Java Developer"))
			.andExpect(jsonPath("$[0].status").value("SAVED"));
	}

	@Test
	void savingAgainUpdatesTheSameApplicationInsteadOfCreatingAnotherOne() throws Exception {
		save(this.userId, this.jobId, "SAVED", "first").andExpect(status().isOk());

		save(this.userId, this.jobId, "INTERVIEW", "second").andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("INTERVIEW"))
			.andExpect(jsonPath("$.notes").value("second"));

		assertThat(this.repository.count()).isEqualTo(1);
	}

	@Test
	void missingOrNullNotesClearTheNotes() throws Exception {
		save(this.userId, this.jobId, "SAVED", "something").andExpect(status().isOk());

		save(this.userId, this.jobId, "SAVED", null).andExpect(status().isOk())
			.andExpect(jsonPath("$.notes").doesNotExist());
		assertThat(this.repository.findByUserId(this.userId).get(0).getNotes()).isNull();

		save(this.userId, this.jobId, "SAVED", "again").andExpect(status().isOk());
		this.mockMvc
			.perform(put("/users/me/applications/" + this.jobId).with(LoggedInMockMvcConfiguration.as(this.userId))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"status\":\"SAVED\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.notes").doesNotExist());
	}

	@Test
	void appliedAtIsFilledTheFirstTimeTheStatusBecomesAppliedAndKeptAfterwards() throws Exception {
		save(this.userId, this.jobId, "SAVED", null).andExpect(jsonPath("$.appliedAt").doesNotExist());

		String applied = save(this.userId, this.jobId, "APPLIED", null).andExpect(status().isOk())
			.andExpect(jsonPath("$.appliedAt").isString())
			.andReturn()
			.getResponse()
			.getContentAsString();
		String appliedAt = JsonPath.read(applied, "$.appliedAt");

		save(this.userId, this.jobId, "INTERVIEW", null).andExpect(jsonPath("$.appliedAt").value(appliedAt));
		save(this.userId, this.jobId, "REJECTED", null).andExpect(jsonPath("$.appliedAt").value(appliedAt));
		save(this.userId, this.jobId, "APPLIED", null).andExpect(jsonPath("$.appliedAt").value(appliedAt));
	}

	@Test
	void createdDirectlyAsAppliedAlreadyHasAppliedAt() throws Exception {
		save(this.userId, this.jobId, "APPLIED", null).andExpect(status().isOk())
			.andExpect(jsonPath("$.appliedAt").isString());
	}

	@Test
	void rejectsMissingNullOrInvalidStatus() throws Exception {
		String[] bodies = { "{}", "{\"notes\":\"x\"}", "{\"status\":null}", "{\"status\":\"MAYBE\"}",
				"{\"status\":\"applied\"}", "{\"status\":\"\"}", "" };
		for (String body : bodies) {
			putBody(this.userId, this.jobId, body).andExpect(status().isBadRequest());
		}
		assertThat(this.repository.count()).isZero();
	}

	@Test
	void acceptsNotesOfExactlyFiveThousandCharactersAndRejectsLonger() throws Exception {
		save(this.userId, this.jobId, "SAVED", "n".repeat(5000)).andExpect(status().isOk());

		save(this.userId, this.jobId, "SAVED", "n".repeat(5001)).andExpect(status().isBadRequest());
		assertThat(this.repository.findByUserId(this.userId).get(0).getNotes()).hasSize(5000);
	}

	@Test
	void savingReturnsNotFoundForUnknownUserOrJob() throws Exception {
		save(999999, this.jobId, "SAVED", null).andExpect(status().isNotFound());
		save(this.userId, 999999, "SAVED", null).andExpect(status().isNotFound());
		assertThat(this.repository.count()).isZero();
	}

	@Test
	void listsOnlyTheApplicationsOfTheUser() throws Exception {
		long otherUser = createUser("Ana");
		save(this.userId, this.jobId, "SAVED", null).andExpect(status().isOk());
		save(otherUser, this.jobId, "APPLIED", null).andExpect(status().isOk());

		this.mockMvc.perform(get("/users/me/applications").with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].status").value("SAVED"));
		this.mockMvc.perform(get("/users/me/applications").with(LoggedInMockMvcConfiguration.as(otherUser)))
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].status").value("APPLIED"));
	}

	@Test
	void listsAnEmptyListWhenTheUserHasNoApplications() throws Exception {
		this.mockMvc.perform(get("/users/me/applications").with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void ordersTheListFromTheMostRecentlyUpdatedToTheOldest() throws Exception {
		long second = createJob("ext-2", "Kotlin Developer", null);
		long third = createJob("ext-3", "Go Developer", "Globex");
		save(this.userId, this.jobId, "SAVED", null);
		Thread.sleep(20);
		save(this.userId, second, "SAVED", null);
		Thread.sleep(20);
		save(this.userId, third, "SAVED", null);

		this.mockMvc.perform(get("/users/me/applications").with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(jsonPath("$.length()").value(3))
			.andExpect(jsonPath("$[0].jobId").value(third))
			.andExpect(jsonPath("$[1].jobId").value(second))
			.andExpect(jsonPath("$[2].jobId").value(this.jobId))
			.andExpect(jsonPath("$[1].company").doesNotExist());

		// Atualizar a mais antiga a coloca no topo
		Thread.sleep(20);
		save(this.userId, this.jobId, "APPLIED", null);
		this.mockMvc.perform(get("/users/me/applications").with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(jsonPath("$[0].jobId").value(this.jobId))
			.andExpect(jsonPath("$[1].jobId").value(third))
			.andExpect(jsonPath("$[2].jobId").value(second));
	}

	@Test
	void filtersTheListByStatus() throws Exception {
		long second = createJob("ext-2", "Kotlin Developer", "Acme");
		long third = createJob("ext-3", "Go Developer", "Globex");
		save(this.userId, this.jobId, "SAVED", null);
		save(this.userId, second, "APPLIED", null);
		save(this.userId, third, "APPLIED", null);

		this.mockMvc
			.perform(get("/users/me/applications").with(LoggedInMockMvcConfiguration.as(this.userId))
				.param("status", "APPLIED"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(2))
			.andExpect(jsonPath("$[0].status").value("APPLIED"))
			.andExpect(jsonPath("$[1].status").value("APPLIED"));
		this.mockMvc
			.perform(get("/users/me/applications").with(LoggedInMockMvcConfiguration.as(this.userId))
				.param("status", "SAVED"))
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].jobId").value(this.jobId));
		this.mockMvc
			.perform(get("/users/me/applications").with(LoggedInMockMvcConfiguration.as(this.userId))
				.param("status", "DISCARDED"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void listingRejectsInvalidStatus() throws Exception {
		for (String invalid : new String[] { "MAYBE", "applied", "APPLIED2" }) {
			this.mockMvc
				.perform(get("/users/me/applications").with(LoggedInMockMvcConfiguration.as(this.userId))
					.param("status", invalid))
				.andExpect(status().isBadRequest());
		}
	}

	@Test
	void anEmptyStatusMeansNoFilter() throws Exception {
		save(this.userId, this.jobId, "SAVED", null);

		this.mockMvc
			.perform(get("/users/me/applications").with(LoggedInMockMvcConfiguration.as(this.userId))
				.param("status", ""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1));
	}

	@Test
	void listingReturnsNotFoundForUnknownUser() throws Exception {
		this.mockMvc.perform(get("/users/me/applications").with(LoggedInMockMvcConfiguration.as(999999)))
			.andExpect(status().isNotFound());
	}

	@Test
	void deletesTheApplicationButNotTheJobNorTheUser() throws Exception {
		long second = createJob("ext-2", "Kotlin Developer", "Acme");
		save(this.userId, this.jobId, "SAVED", null);
		save(this.userId, second, "SAVED", null);

		this.mockMvc
			.perform(delete("/users/me/applications/" + this.jobId).with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(status().isNoContent());

		assertThat(this.repository.count()).isEqualTo(1);
		assertThat(this.jobRepository.count()).isEqualTo(2);
		this.mockMvc.perform(get("/users/me/applications").with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].jobId").value(second));
		this.mockMvc.perform(get("/users/me").with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(status().isOk());
	}

	@Test
	void deletingReturnsNotFoundForUnknownApplicationOrUser() throws Exception {
		this.mockMvc
			.perform(delete("/users/me/applications/" + this.jobId).with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(status().isNotFound());
		this.mockMvc.perform(delete("/users/me/applications/999999").with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(status().isNotFound());
		this.mockMvc
			.perform(delete("/users/me/applications/" + this.jobId).with(LoggedInMockMvcConfiguration.as(999999)))
			.andExpect(status().isNotFound());
	}

	@Test
	void deletingTwiceReturnsNotFoundTheSecondTime() throws Exception {
		save(this.userId, this.jobId, "SAVED", null);

		this.mockMvc
			.perform(delete("/users/me/applications/" + this.jobId).with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(status().isNoContent());
		this.mockMvc
			.perform(delete("/users/me/applications/" + this.jobId).with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(status().isNotFound());
	}

	@Test
	void blocksDeletingAUserThatHasApplicationsAndAllowsItAfterTheyAreRemoved() throws Exception {
		save(this.userId, this.jobId, "SAVED", null);

		this.mockMvc.perform(delete("/users/me").with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(status().isConflict());
		assertThat(this.userRepository.existsById(this.userId)).isTrue();
		assertThat(this.repository.count()).isEqualTo(1);

		this.mockMvc
			.perform(delete("/users/me/applications/" + this.jobId).with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(status().isNoContent());
		this.mockMvc.perform(delete("/users/me").with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(status().isNoContent());
	}

	@Test
	void anotherUserWithoutApplicationsCanStillBeDeleted() throws Exception {
		long otherUser = createUser("Ana");
		save(this.userId, this.jobId, "SAVED", null);

		this.mockMvc.perform(delete("/users/me").with(LoggedInMockMvcConfiguration.as(otherUser)))
			.andExpect(status().isNoContent());
	}

	@Test
	void documentsTheApplicationApisInTheSwagger() throws Exception {
		this.mockMvc.perform(get("/v3/api-docs"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.paths['/users/me/applications'].get.tags[0]").value("Applications"))
			.andExpect(jsonPath("$.paths['/users/me/applications'].get.summary").value("List applications"))
			.andExpect(jsonPath("$.paths['/users/me/applications'].get.responses['400']").exists())
			.andExpect(jsonPath("$.paths['/users/me/applications/{jobId}'].put.summary").value("Save application"))
			.andExpect(jsonPath("$.paths['/users/me/applications/{jobId}'].put.responses['400']").exists())
			.andExpect(jsonPath("$.paths['/users/me/applications/{jobId}'].put.responses['404']").exists())
			.andExpect(jsonPath("$.paths['/users/me/applications/{jobId}'].delete.summary").value("Delete application"))
			.andExpect(jsonPath("$.paths['/users/me/applications/{jobId}'].delete.responses['204']").exists())
			.andExpect(jsonPath("$.paths['/users/me'].delete.responses['409']").exists());
	}

	private ResultActions save(long userId, long jobId, String status, String notes) throws Exception {
		String body = "{\"status\":\"" + status + "\""
				+ ((notes != null) ? ",\"notes\":\"" + notes + "\"" : ",\"notes\":null") + "}";
		return putBody(userId, jobId, body);
	}

	private ResultActions putBody(long userId, long jobId, String body) throws Exception {
		return this.mockMvc.perform(put("/users/me/applications/" + jobId).with(LoggedInMockMvcConfiguration.as(userId))
			.contentType(MediaType.APPLICATION_JSON)
			.content(body));
	}

	private long createUser(String name) {
		return this.userRepository.save(new User(name)).getId();
	}

	private long createJob(String externalId, String title, String company) {
		return this.jobRepository
			.save(Job.builder()
				.source(Source.MEU_PADRINHO)
				.externalId(externalId)
				.title(title)
				.company(company)
				.active(true)
				.syncedAt(LocalDateTime.now())
				.build())
			.getId();
	}

}
