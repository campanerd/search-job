package br.com.searchjob.sync.service;

import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.Requirement;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.model.ProfileTechnology;
import br.com.searchjob.profile.repository.ProfileRepository;
import br.com.searchjob.profile.repository.ProfileTechnologyRepository;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite::memory:")
class SyncFilterBuilderTests {

	@Autowired
	private SyncFilterBuilder builder;

	@Autowired
	private ProfileRepository profileRepository;

	@Autowired
	private ProfileTechnologyRepository profileTechnologyRepository;

	@Autowired
	private TechnologyRepository technologyRepository;

	@Autowired
	private UserRepository userRepository;

	private long userId;

	@BeforeEach
	void prepare() {
		cleanTables();
		this.userId = this.userRepository.save(new User("Davi")).getId();
	}

	// O banco em memória é compartilhado entre as classes de teste: filhos antes dos pais
	@AfterEach
	void cleanTables() {
		this.profileTechnologyRepository.deleteAll();
		this.profileRepository.deleteAll();
		this.technologyRepository.deleteAll();
		this.userRepository.deleteAll();
	}

	@Test
	void profileFiltersGoAsTheyAreAndWithoutRequiredTechnologiesThereIsNoTerm() {
		this.profileRepository.save(new Profile(this.userId, "Full", Level.JUNIOR, Area.BACKEND, WorkMode.REMOTE,
				ContractType.CLT, "Recife", "PE", 5000));

		List<JobFilter> filters = this.builder.build(null);

		assertThat(filters).hasSize(1);
		JobFilter filter = filters.get(0);
		assertThat(filter.levels()).containsExactly(Level.JUNIOR);
		assertThat(filter.areas()).containsExactly(Area.BACKEND);
		assertThat(filter.workModes()).containsExactly(WorkMode.REMOTE);
		assertThat(filter.contractTypes()).containsExactly(ContractType.CLT);
		assertThat(filter.searchTerm()).isNull();
	}

	@Test
	void emptyProfileFiltersMeanNoFilter() {
		this.profileRepository.save(new Profile(this.userId, "Open", null, null, null, null, null, null, null));

		JobFilter filter = this.builder.build(List.of()).get(0);

		assertThat(filter.levels()).isEmpty();
		assertThat(filter.areas()).isEmpty();
		assertThat(filter.workModes()).isEmpty();
		assertThat(filter.contractTypes()).isEmpty();
	}

	@Test
	void eachRequiredTechnologyIsATermAndPreferredOrAvoidAreIgnored() {
		long profileId = this.profileRepository
			.save(new Profile(this.userId, "Backend", Level.JUNIOR, null, null, null, null, null, null))
			.getId();
		link(profileId, "Java", Requirement.REQUIRED);
		link(profileId, "SQL", Requirement.REQUIRED);
		link(profileId, "Docker", Requirement.PREFERRED);
		link(profileId, "PHP", Requirement.AVOID);

		List<JobFilter> filters = this.builder.build(null);

		assertThat(filters).extracting(JobFilter::searchTerm).containsExactlyInAnyOrder("Java", "SQL");
	}

	@Test
	void profileIdsPickOnlyThoseProfilesInTheOrderGiven() {
		long first = save("First", Level.JUNIOR);
		save("Second", Level.MID);
		long third = save("Third", Level.SENIOR);

		List<JobFilter> filters = this.builder.build(List.of(third, first));

		assertThat(filters).extracting((filter) -> filter.levels().iterator().next())
			.containsExactly(Level.SENIOR, Level.JUNIOR);
	}

	@Test
	void unknownProfileIsA404ListingTheMissingIds() {
		long first = save("First", Level.JUNIOR);

		assertThatThrownBy(() -> this.builder.build(List.of(first, 777L, 888L)))
			.isInstanceOfSatisfying(ResponseStatusException.class, (ex) -> {
				assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
				assertThat(ex.getReason()).isEqualTo("Profile(s) not found: [777, 888]");
			});
	}

	@Test
	void manyIdsAreLoadedInBlocksWithoutBreakingTheQuery() {
		long first = save("First", Level.JUNIOR);
		List<Long> ids = new ArrayList<>(List.of(first));
		for (long id = 100_000; id < 101_300; id++) {
			ids.add(id);
		}

		assertThatThrownBy(() -> this.builder.build(ids)).isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("Profile(s) not found");
	}

	private long save(String name, Level level) {
		return this.profileRepository.save(new Profile(this.userId, name, level, null, null, null, null, null, null))
			.getId();
	}

	private void link(long profileId, String technologyName, Requirement requirement) {
		Technology technology = this.technologyRepository.save(new Technology(technologyName));
		this.profileTechnologyRepository.save(new ProfileTechnology(profileId, technology.getId(), requirement));
	}

}
