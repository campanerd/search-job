package br.com.searchjob.profile.repository;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.Requirement;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.model.ProfileTechnology;
import br.com.searchjob.profile.repository.ProfileJobScorer.Evaluation;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Pontuação sem Spring e sem banco. */
class ProfileJobScorerTests {

	private static final Map<Long, String> NAMES = Map.of(1L, "Java", 2L, "Spring", 3L, "PHP");

	private static final Profile EMPTY_PROFILE = new Profile(1L, "p", null, null, null, null, null, null, null);

	@Test
	void sumsOnlyThePreferredWeightsTheJobHas() {
		List<ProfileTechnology> links = List.of(new ProfileTechnology(1L, 1L, Requirement.PREFERRED, 4),
				new ProfileTechnology(1L, 2L, Requirement.PREFERRED, 6));

		Evaluation evaluation = ProfileJobScorer.evaluate(job(), EMPTY_PROFILE, links, Set.of(2L, 9L), NAMES);

		assertThat(evaluation.score()).isEqualTo(6);
		assertThat(evaluation.technologiesKnown()).isTrue();
		assertThat(evaluation.matchedPreferred()).containsExactly("Spring");
	}

	@Test
	void eliminatesWhenARequiredIsMissingOrAnAvoidIsPresent() {
		List<ProfileTechnology> required = List.of(new ProfileTechnology(1L, 1L, Requirement.REQUIRED));
		List<ProfileTechnology> avoid = List.of(new ProfileTechnology(1L, 3L, Requirement.AVOID));

		assertThat(ProfileJobScorer.evaluate(job(), EMPTY_PROFILE, required, Set.of(2L), NAMES)).isNull();
		assertThat(ProfileJobScorer.evaluate(job(), EMPTY_PROFILE, avoid, Set.of(3L), NAMES)).isNull();
		assertThat(ProfileJobScorer.evaluate(job(), EMPTY_PROFILE, required, Set.of(1L), NAMES).matchedRequired())
			.containsExactly("Java");
	}

	@Test
	void jobWithoutKnownTechnologiesIsKeptWithNoPoints() {
		List<ProfileTechnology> links = List.of(new ProfileTechnology(1L, 1L, Requirement.REQUIRED),
				new ProfileTechnology(1L, 2L, Requirement.PREFERRED, 5));

		Evaluation evaluation = ProfileJobScorer.evaluate(job(), EMPTY_PROFILE, links, Set.of(), NAMES);

		assertThat(evaluation).isNotNull();
		assertThat(evaluation.technologiesKnown()).isFalse();
		assertThat(evaluation.score()).isZero();
	}

	@Test
	void listsTheFilledProfileFiltersTheJobDoesNotHave() {
		Profile profile = new Profile(1L, "p", Level.JUNIOR, Area.BACKEND, WorkMode.REMOTE, ContractType.CLT, "Rio",
				"RJ", 3000);

		assertThat(ProfileJobScorer.unknownFields(job(), profile)).containsExactly("level", "area", "workMode",
				"contractType", "city", "state", "salary");
		assertThat(ProfileJobScorer.unknownFields(job(), EMPTY_PROFILE)).isEmpty();
	}

	private static Job job() {
		return Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId("x")
			.title("t")
			.active(true)
			.syncedAt(LocalDateTime.of(2026, 12, 1, 12, 0))
			.build();
	}

}
