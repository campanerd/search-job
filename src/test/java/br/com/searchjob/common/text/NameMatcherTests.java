package br.com.searchjob.common.text;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class NameMatcherTests {

	@Test
	void ignoresCaseAccentsAndExtraSpaces() {
		assertThat(NameMatcher.matches("Inglês", "INGLES")).isTrue();
		assertThat(NameMatcher.matches("  spring   boot ", "Spring Boot")).isTrue();
		assertThat(NameMatcher.normalize("Programação  Orientada")).isEqualTo("programacao orientada");
	}

	@Test
	void matchesWholeWordsInOrderInEitherDirection() {
		assertThat(NameMatcher.matches("Java", "Java 17")).isTrue();
		assertThat(NameMatcher.matches("Spring", "Spring Boot")).isTrue();
		assertThat(NameMatcher.matches("Spring Boot", "Spring")).isTrue();
		assertThat(NameMatcher.matches("Node", "Node.js")).isTrue();
		assertThat(NameMatcher.matches("C#", "c#")).isTrue();
	}

	@Test
	void neverCutsAWord() {
		assertThat(NameMatcher.matches("Java", "JavaScript")).isFalse();
		assertThat(NameMatcher.matches("SQL", "MySQL")).isFalse();
		assertThat(NameMatcher.matches("C", "C++")).isFalse();
		assertThat(NameMatcher.matches("Boot Spring", "Spring Boot")).isFalse();
		assertThat(NameMatcher.matches("", "Java")).isFalse();
		assertThat(NameMatcher.matches(null, "Java")).isFalse();
	}

	@Test
	void mentionsFindsANameInsideAFreeText() {
		String about = "Fiz um curso de Docker, estudo Kafka e conheço C++ e JavaScript.";

		assertThat(NameMatcher.mentions(about, "docker")).isTrue();
		assertThat(NameMatcher.mentions(about, "C++")).isTrue();
		assertThat(NameMatcher.mentions(about, "Java")).isFalse();
		assertThat(NameMatcher.mentions(about, "Kubernetes")).isFalse();
		// a name of one or two letters is never found in a free text
		assertThat(NameMatcher.mentions("eu vou para casa", "Go")).isFalse();
		assertThat(NameMatcher.mentions(null, "Docker")).isFalse();
	}

}
