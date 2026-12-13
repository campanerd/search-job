package br.com.searchjob.profile.repository;

import br.com.searchjob.profile.enums.Requirement;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.model.ProfileTechnology;
import br.com.searchjob.profile.model.ProfileTechnologyId;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite::memory:")
class ProfileTechnologyRepositoryTests {

	@Autowired
	private ProfileTechnologyRepository repository;

	@Autowired
	private ProfileRepository profileRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private TechnologyRepository technologyRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private User user;

	@BeforeEach
	void cleanTables() {
		this.repository.deleteAll();
		this.profileRepository.deleteAll();
		this.technologyRepository.deleteAll();
		this.userRepository.deleteAll();
		this.user = this.userRepository.saveAndFlush(new User("Ana"));
	}

	@Test
	void savesTheThreeRequirementsAndFindsThemByProfile() {
		Profile profile = saveProfile("Java Backend");
		Technology java = saveTechnology("Java");
		Technology spring = saveTechnology("Spring");
		Technology php = saveTechnology("PHP");
		this.repository.saveAndFlush(new ProfileTechnology(profile.getId(), java.getId(), Requirement.REQUIRED));
		this.repository.saveAndFlush(new ProfileTechnology(profile.getId(), spring.getId(), Requirement.PREFERRED, 3));
		this.repository.saveAndFlush(new ProfileTechnology(profile.getId(), php.getId(), Requirement.AVOID));

		assertThat(this.repository.findByProfileId(profile.getId()))
			.extracting(ProfileTechnology::getTechnologyId, ProfileTechnology::getRequirement)
			.containsExactlyInAnyOrder(tuple(java.getId(), Requirement.REQUIRED),
					tuple(spring.getId(), Requirement.PREFERRED), tuple(php.getId(), Requirement.AVOID));
	}

	@Test
	void weightDefaultsToOneAndIsPersisted() {
		Profile profile = saveProfile("Java Backend");
		Technology java = saveTechnology("Java");
		Technology spring = saveTechnology("Spring");
		this.repository.saveAndFlush(new ProfileTechnology(profile.getId(), java.getId(), Requirement.PREFERRED));
		this.repository.saveAndFlush(new ProfileTechnology(profile.getId(), spring.getId(), Requirement.PREFERRED, 5));

		assertThat(this.repository.findById(new ProfileTechnologyId(profile.getId(), java.getId()))
			.orElseThrow()
			.getWeight()).isEqualTo(1);
		assertThat(this.repository.findById(new ProfileTechnologyId(profile.getId(), spring.getId()))
			.orElseThrow()
			.getWeight()).isEqualTo(5);
	}

	@Test
	void findsNothingForAProfileWithoutTechnologies() {
		Profile profile = saveProfile("Java Backend");

		assertThat(this.repository.findByProfileId(profile.getId())).isEmpty();
	}

	@Test
	void deleteByProfileIdRemovesOnlyThatProfileTechnologies() {
		Profile first = saveProfile("Java Backend");
		Profile second = saveProfile("Go Backend");
		Technology java = saveTechnology("Java");
		Technology go = saveTechnology("Go");
		this.repository.saveAndFlush(new ProfileTechnology(first.getId(), java.getId(), Requirement.REQUIRED));
		this.repository.saveAndFlush(new ProfileTechnology(first.getId(), go.getId(), Requirement.AVOID));
		this.repository.saveAndFlush(new ProfileTechnology(second.getId(), go.getId(), Requirement.REQUIRED));

		this.repository.deleteByProfileId(first.getId());

		assertThat(this.repository.findByProfileId(first.getId())).isEmpty();
		assertThat(this.repository.findByProfileId(second.getId())).extracting(ProfileTechnology::getTechnologyId)
			.containsExactly(go.getId());
	}

	@Test
	void savingTheSameLinkTwiceKeepsASingleRow() {
		Profile profile = saveProfile("Java Backend");
		Technology java = saveTechnology("Java");

		this.repository.saveAndFlush(new ProfileTechnology(profile.getId(), java.getId(), Requirement.REQUIRED));
		this.repository.saveAndFlush(new ProfileTechnology(profile.getId(), java.getId(), Requirement.AVOID));

		assertThat(this.repository.count()).isEqualTo(1);
		assertThat(this.repository.findById(new ProfileTechnologyId(profile.getId(), java.getId()))
			.orElseThrow()
			.getRequirement()).isEqualTo(Requirement.AVOID);
	}

	@Test
	void theDatabaseRejectsTheSameLinkTwice() {
		Profile profile = saveProfile("Java Backend");
		Technology java = saveTechnology("Java");
		this.repository.saveAndFlush(new ProfileTechnology(profile.getId(), java.getId(), Requirement.REQUIRED));

		// Insert direto, sem passar pelo JPA (o save() de uma chave já existente só
		// atualiza)
		assertThatThrownBy(() -> this.jdbcTemplate.update(
				"INSERT INTO profile_technology (profile_id, technology_id, requirement) VALUES (?, ?, ?)",
				profile.getId(), java.getId(), "PREFERRED"))
			.isInstanceOf(DataAccessException.class)
			.hasMessageContaining("UNIQUE constraint failed");
	}

	@Test
	void requirementIsStoredAsTextAndWeightDefaultsToOneInTheDatabase() {
		Profile profile = saveProfile("Java Backend");
		Technology java = saveTechnology("Java");
		Technology spring = saveTechnology("Spring");
		this.repository.saveAndFlush(new ProfileTechnology(profile.getId(), java.getId(), Requirement.PREFERRED, 4));
		this.jdbcTemplate.update(
				"INSERT INTO profile_technology (profile_id, technology_id, requirement) VALUES (?, ?, ?)",
				profile.getId(), spring.getId(), "AVOID");

		assertThat(this.jdbcTemplate.queryForObject(
				"SELECT requirement FROM profile_technology WHERE technology_id = ?", String.class, java.getId()))
			.isEqualTo("PREFERRED");
		assertThat(this.jdbcTemplate.queryForObject("SELECT weight FROM profile_technology WHERE technology_id = ?",
				Integer.class, java.getId()))
			.isEqualTo(4);
		assertThat(this.jdbcTemplate.queryForObject("SELECT weight FROM profile_technology WHERE technology_id = ?",
				Integer.class, spring.getId()))
			.isEqualTo(1);
	}

	private Profile saveProfile(String name) {
		return this.profileRepository
			.saveAndFlush(new Profile(this.user.getId(), name, null, null, null, null, null, null, null));
	}

	private Technology saveTechnology(String name) {
		return this.technologyRepository.saveAndFlush(new Technology(name));
	}

}
