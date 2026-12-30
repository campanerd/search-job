package br.com.searchjob.ai.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class ContactMaskerTests {

	@ParameterizedTest
	@ValueSource(strings = { "ana.souza+vagas@example.com.br", "ana @ example.com", "https://ana.dev/portfolio?x=1",
			"www.ana.dev", "linkedin.com/in/ana-souza", "br.linkedin.com/in/ana", "github.com/anasouza",
			"(11) 98765-4321", "11 98765 4321", "11987654321", "+55 (11) 98765-4321", "+55 11 98765-4321",
			"(19) 3232-1010", "98765-4321", "+351 912 345 678", "912 345 678", "912345678", "123.456.789-09",
			"12.345.678-9", "12.345.678-X", "13010-100", "Data de nascimento: 01/02/2003", "Nasc. 1/2/03" })
	void takesOutContactsAndDocuments(String personal) {
		assertThat(ContactMasker.mask("Ana | " + personal + " | Java")).isEqualTo("Ana | [removido] | Java");
	}

	@ParameterizedTest
	@ValueSource(strings = { "Estágio (01/2022 - 12/2023)", "2019-2021", "2019 - 2021", "de 2018 a 2020",
			"Java 21, Spring Boot 3.5 e PostgreSQL 17", "reduzi o tempo de 1200 ms para 300 ms",
			"atendi 10.000 usuários e 1.000.000 de requisições", "carga horária: 1200 horas", "C#, .NET 8, Node.js",
			"ISO 27001", "projeto no GitHub com 15 estrelas" })
	void keepsWhatMattersForTheProfile(String text) {
		assertThat(ContactMasker.mask(text)).isEqualTo(text);
	}

	@Test
	void isFastWithAHostileText() {
		for (String piece : new String[] { "a.", "1", "1 ", "(1", "+1-", "@a", "a@a.", "www.", "nasc " }) {
			String text = piece.repeat(30_000 / piece.length());
			assertTimeoutPreemptively(Duration.ofSeconds(5), () -> ContactMasker.mask(text));
		}
	}

}
