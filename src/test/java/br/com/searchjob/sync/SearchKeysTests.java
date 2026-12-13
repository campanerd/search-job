package br.com.searchjob.sync;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SearchKeysTests {

	private static <T> Set<T> ordered(List<T> values) {
		return new LinkedHashSet<>(values);
	}

	@Test
	void buildsAReadableKey() {
		JobFilter filter = new JobFilter(Set.of(Level.JUNIOR, Level.MID), Set.of(Area.BACKEND), null, null, "java");

		assertThat(SearchKeys.of(Source.MEU_PADRINHO, filter))
			.isEqualTo("MEU_PADRINHO|levels=JUNIOR,MID|areas=BACKEND|workModes=|contractTypes=|term=java");
	}

	@Test
	void includesWorkModesAndContractTypes() {
		JobFilter filter = new JobFilter(null, null, Set.of(WorkMode.REMOTE), Set.of(ContractType.CLT), null);

		assertThat(SearchKeys.of(Source.MEU_PADRINHO, filter))
			.isEqualTo("MEU_PADRINHO|levels=|areas=|workModes=REMOTE|contractTypes=CLT|term=");
	}

	@Test
	void doesNotDependOnTheOrderOfTheValues() {
		JobFilter first = new JobFilter(ordered(List.of(Level.MID, Level.JUNIOR, Level.INTERN)),
				ordered(List.of(Area.DEVOPS, Area.BACKEND)), ordered(List.of(WorkMode.REMOTE, WorkMode.HYBRID)),
				ordered(List.of(ContractType.PJ, ContractType.CLT)), "java");
		JobFilter second = new JobFilter(ordered(List.of(Level.INTERN, Level.JUNIOR, Level.MID)),
				ordered(List.of(Area.BACKEND, Area.DEVOPS)), ordered(List.of(WorkMode.HYBRID, WorkMode.REMOTE)),
				ordered(List.of(ContractType.CLT, ContractType.PJ)), "java");

		assertThat(SearchKeys.of(Source.MEU_PADRINHO, first)).isEqualTo(SearchKeys.of(Source.MEU_PADRINHO, second));
	}

	@Test
	void ignoresCaseAndSpacesOfTheSearchTerm() {
		JobFilter plain = new JobFilter(null, null, null, null, "java");
		JobFilter messy = new JobFilter(null, null, null, null, "  JaVa  ");

		assertThat(SearchKeys.of(Source.MEU_PADRINHO, messy)).isEqualTo(SearchKeys.of(Source.MEU_PADRINHO, plain));
	}

	@Test
	void treatsABlankOrNullTermAsNoTerm() {
		String withoutTerm = SearchKeys.of(Source.MEU_PADRINHO, JobFilter.empty());

		assertThat(SearchKeys.of(Source.MEU_PADRINHO, new JobFilter(null, null, null, null, "   ")))
			.isEqualTo(withoutTerm);
		assertThat(withoutTerm).endsWith("|term=");
	}

	@Test
	void treatsEmptySetsAndNullSetsTheSame() {
		JobFilter empties = new JobFilter(Set.of(), Set.of(), Set.of(), Set.of(), null);

		assertThat(SearchKeys.of(Source.MEU_PADRINHO, empties))
			.isEqualTo(SearchKeys.of(Source.MEU_PADRINHO, JobFilter.empty()));
	}

	@Test
	void emptyFilterGivesAStableKey() {
		assertThat(SearchKeys.of(Source.MEU_PADRINHO, JobFilter.empty()))
			.isEqualTo("MEU_PADRINHO|levels=|areas=|workModes=|contractTypes=|term=")
			.isEqualTo(SearchKeys.of(Source.MEU_PADRINHO, JobFilter.empty()));
	}

	@Test
	void differentSourcesGiveDifferentKeys() {
		JobFilter filter = new JobFilter(Set.of(Level.JUNIOR), null, null, null, "java");

		String key = SearchKeys.of(Source.MEU_PADRINHO, filter);

		for (Source other : Source.values()) {
			if (other != Source.MEU_PADRINHO) {
				assertThat(SearchKeys.of(other, filter)).isNotEqualTo(key);
			}
		}
		assertThat(key).startsWith("MEU_PADRINHO|");
	}

	@Test
	void differentValuesGiveDifferentKeys() {
		String base = SearchKeys.of(Source.MEU_PADRINHO, new JobFilter(Set.of(Level.JUNIOR), null, null, null, "java"));

		assertThat(SearchKeys.of(Source.MEU_PADRINHO, new JobFilter(Set.of(Level.MID), null, null, null, "java")))
			.isNotEqualTo(base);
		assertThat(SearchKeys.of(Source.MEU_PADRINHO, new JobFilter(Set.of(Level.JUNIOR), null, null, null, "kotlin")))
			.isNotEqualTo(base);
		assertThat(SearchKeys.of(Source.MEU_PADRINHO,
				new JobFilter(Set.of(Level.JUNIOR), Set.of(Area.BACKEND), null, null, "java")))
			.isNotEqualTo(base);
		// o mesmo valor em outro campo não pode gerar a mesma chave
		assertThat(SearchKeys.of(Source.MEU_PADRINHO, new JobFilter(null, null, Set.of(WorkMode.REMOTE), null, null)))
			.isNotEqualTo(SearchKeys.of(Source.MEU_PADRINHO,
					new JobFilter(null, null, null, Set.of(ContractType.CLT), null)));
	}

	@Test
	void keyOfExactlyTheLimitIsAccepted() {
		int prefixLength = SearchKeys.of(Source.MEU_PADRINHO, JobFilter.empty()).length();
		String term = "a".repeat(SearchKeys.MAX_LENGTH - prefixLength);

		String key = SearchKeys.of(Source.MEU_PADRINHO, new JobFilter(null, null, null, null, term));

		assertThat(key).hasSize(SearchKeys.MAX_LENGTH);
	}

	@Test
	void rejectsAKeyLongerThanTheColumn() {
		String term = "a".repeat(SearchKeys.MAX_LENGTH);
		JobFilter filter = new JobFilter(null, null, null, null, term);

		assertThatThrownBy(() -> SearchKeys.of(Source.MEU_PADRINHO, filter))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("500");
	}

}
