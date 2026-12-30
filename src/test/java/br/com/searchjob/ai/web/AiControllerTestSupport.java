package br.com.searchjob.ai.web;

import br.com.searchjob.ai.FakeAiClient;
import br.com.searchjob.ai.repository.ApplicationAnswerRepository;
import br.com.searchjob.ai.repository.JobAnalysisRepository;
import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.model.JobTechnology;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.jobapplication.repository.JobApplicationRepository;
import br.com.searchjob.profile.enums.Requirement;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.model.ProfileTechnology;
import br.com.searchjob.profile.repository.ProfileRepository;
import br.com.searchjob.profile.repository.ProfileTechnologyRepository;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import br.com.searchjob.user.enums.SkillLevel;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.model.UserSkill;
import br.com.searchjob.user.repository.UserRepository;
import br.com.searchjob.user.repository.UserSkillRepository;
import br.com.searchjob.support.LoggedInMockMvcConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;

/**
 * Data and cleaning shared by the tests of the AI APIs. Rows are written straight into
 * the repositories (no real job source exists in the tests).
 */
abstract class AiControllerTestSupport {

	@Autowired
	protected FakeAiClient fakeAi;

	@Autowired
	protected ApplicationAnswerRepository answerRepository;

	@Autowired
	protected JobAnalysisRepository analysisRepository;

	@Autowired
	protected JobRepository jobRepository;

	@Autowired
	protected JobTechnologyRepository jobTechnologyRepository;

	@Autowired
	protected JobApplicationRepository jobApplicationRepository;

	@Autowired
	protected ProfileRepository profileRepository;

	@Autowired
	protected ProfileTechnologyRepository profileTechnologyRepository;

	@Autowired
	protected TechnologyRepository technologyRepository;

	@Autowired
	protected UserRepository userRepository;

	@Autowired
	protected UserSkillRepository userSkillRepository;

	@BeforeEach
	void resetFakeAndTables() {
		cleanTables();
		this.fakeAi.reset();
	}

	// The in-memory database is shared by the test classes of the same context: children
	// before parents
	@AfterEach
	void cleanTables() {
		this.answerRepository.deleteAll();
		this.analysisRepository.deleteAll();
		this.jobApplicationRepository.deleteAll();
		this.userSkillRepository.deleteAll();
		this.profileTechnologyRepository.deleteAll();
		this.profileRepository.deleteAll();
		this.jobTechnologyRepository.deleteAll();
		this.jobRepository.deleteAll();
		this.technologyRepository.deleteAll();
		this.userRepository.deleteAll();
	}

	protected long createUser(String name, String about) {
		User user = new User(name);
		user.changeAbout(about);
		long id = this.userRepository.save(user).getId();
		// the requests of the test go as the user it just created
		LoggedInMockMvcConfiguration.loginAs(id);
		return id;
	}

	protected long createJob(String externalId, String title, String description, String... technologies) {
		long jobId = this.jobRepository
			.save(Job.builder()
				.source(Source.MEU_PADRINHO)
				.externalId(externalId)
				.title(title)
				.company("Acme")
				.description(description)
				.active(true)
				.syncedAt(LocalDateTime.now())
				.build())
			.getId();
		for (String technology : technologies) {
			this.jobTechnologyRepository.save(new JobTechnology(jobId, technologyId(technology)));
		}
		return jobId;
	}

	protected long technologyId(String name) {
		return this.technologyRepository.findByNameIgnoreCase(name)
			.orElseGet(() -> this.technologyRepository.save(new Technology(name)))
			.getId();
	}

	protected void addSkill(long userId, String technology, SkillLevel level) {
		this.userSkillRepository.save(new UserSkill(userId, technologyId(technology), level));
	}

	protected long createProfile(long userId, String name, String intent) {
		Profile profile = new Profile(userId, name, null, null, null, null, null, null, null);
		profile.changeIntent(intent);
		return this.profileRepository.save(profile).getId();
	}

	protected void addProfileTechnology(long profileId, String technology, Requirement requirement) {
		this.profileTechnologyRepository.save(new ProfileTechnology(profileId, technologyId(technology), requirement));
	}

}
