package br.com.searchjob.ai.service;

import br.com.searchjob.user.dto.UserSkillResponse;
import br.com.searchjob.user.enums.SkillLevel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** What counts as declared by the user, which decides the undeclaredClaims of a draft. */
class DeclaredKnowledgeTests {

	private static final DeclaredKnowledge KNOWLEDGE = new DeclaredKnowledge(
			List.of(new UserSkillResponse(1L, "Java", SkillLevel.BASIC),
					new UserSkillResponse(2L, "Inglês", SkillLevel.INTERMEDIATE)),
			List.of("Spring Boot"), "Fiz um curso de Docker e uso Go no dia a dia.");

	@Test
	void aSkillCountsWithoutCaseOrAccents() {
		assertThat(KNOWLEDGE.declares("java")).isTrue();
		assertThat(KNOWLEDGE.declares("INGLES")).isTrue();
	}

	@Test
	void aTechnologyOfAProfileCountsAndMatchesWholeWords() {
		assertThat(KNOWLEDGE.declares("Spring")).isTrue();
		assertThat(KNOWLEDGE.declares("spring boot")).isTrue();
		assertThat(KNOWLEDGE.declares("JavaScript")).isFalse();
	}

	@Test
	void theAboutTextCountsWhenItMentionsTheNameAsAWholeWord() {
		assertThat(KNOWLEDGE.declares("Docker")).isTrue();
		assertThat(KNOWLEDGE.declares("Kubernetes")).isFalse();
		// a name of one or two letters is never found in a free text
		assertThat(KNOWLEDGE.declares("Go")).isFalse();
	}

	@Test
	void withoutAboutOnlyTheSkillsAndTheProfilesCount() {
		DeclaredKnowledge withoutAbout = new DeclaredKnowledge(List.of(), List.of(), null);

		assertThat(withoutAbout.declares("Java")).isFalse();
	}

}
