package br.com.searchjob.sync.apibr;

import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Level and work mode in the title of an issue. Every title here is invented. */
class ApiBrTitleReaderTests {

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			Estágio em desenvolvimento               | INTERN
			Estagiário(a) de TI                      | INTERN
			ESTAGIÁRIA Front-end                     | INTERN
			Software Engineer Intern                 | INTERN
			Desenvolvedor Java Júnior                | JUNIOR
			Desenvolvedora Junior - Exemplo SA       | JUNIOR
			Dev PHP Jr.                              | JUNIOR
			[JR] Analista de Sistemas                | JUNIOR
			Desenvolvedor Pleno (Java)               | MID
			Desenvolvedora Plena                     | MID
			Dev Java/PL - 100% Remoto                | MID
			Dev Java PL-100% remoto                  | MID
			Mid-level Backend Developer              | MID
			Desenvolvedor Java SR                    | SENIOR
			Full Stack Senior                        | SENIOR
			Pessoa Desenvolvedora SÊNIOR             | SENIOR
			Analista Sênior de Sistemas              | SENIOR
			Especialista em Java                     | SPECIALIST
			Tech Lead                                | TECH_LEAD
			TechLead Java                            | TECH_LEAD
			Lead Backend Engineer                    | TECH_LEAD
			Coordenador de Desenvolvimento           | COORDINATOR
			Coordenadora de TI                       | COORDINATOR
			Desenvolvedor PL/SQL Sênior              | SENIOR
			""")
	void readsTheLevel(String title, Level expected) {
		assertThat(ApiBrTitleReader.levelOf(title)).isEqualTo(expected);
	}

	@ParameterizedTest
	@ValueSource(strings = { "Desenvolvedor Java", "Desenvolvedor PLATAFORMA", "Desenvolvedor PL/SQL",
			"Desenvolvedor PL SQL", "Programador PL-SQL", "Dev PL/pgSQL", "Programador PL/I",
			"Instrutor Power BI PL-300", "SRE", "Engenheiro SRE", "Lead Generation Analyst", "Geração de lead",
			"Analista de lead time", "Analista de Leads", "Internal Tools Developer", "Desenvolvedor Middleware",
			"Empresa em pleno crescimento busca dev", "Consultor na Senior Sistemas", "Nível de senioridade a definir",
			"" })
	void aTitleWithoutALevelGivesNull(String title) {
		assertThat(ApiBrTitleReader.levelOf(title)).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = { "Desenvolvedor Pleno/Sênior", "Dev Java JR E PL", "Jr., Pl. ou Sr.", "Júnior a Sênior",
			"Senior Tech Lead", "Especialista Sênior", "Mid/Senior Developer", "Estágio ou Júnior" })
	void aTitleWithTwoLevelsGivesNull(String title) {
		assertThat(ApiBrTitleReader.levelOf(title)).isNull();
	}

	@Test
	void aLevelRepeatedInOtherWordsIsStillOneLevel() {
		assertThat(ApiBrTitleReader.levelOf("[SR] Senior Java Developer")).isEqualTo(Level.SENIOR);
	}

	@ParameterizedTest
	@ValueSource(strings = { "Dev Java (não júnior)", "Dev Java, não é para júnior" })
	void aDeniedLevelGivesNull(String title) {
		assertThat(ApiBrTitleReader.levelOf(title)).isNull();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			[Remoto] Java Developer                    | REMOTE
			[REMOTO] Dev Java                          | REMOTE
			Vaga remota para dev Java                  | REMOTE
			Dev Java - 100% remoto                     | REMOTE
			Java Developer (Remote)                    | REMOTE
			Dev Java, Home Office                     | REMOTE
			Dev Java #homeoffice                       | REMOTE
			Dev Java remoto - não precisa de inglês    | REMOTE
			[Híbrido] Dev Java                         | HYBRID
			Dev Java hibrida SP                        | HYBRID
			Hybrid Java Developer                      | HYBRID
			Dev Java - Híbrido 3x por semana           | HYBRID
			Desenvolvedor Mobile - Híbrido             | HYBRID
			[PRESENCIAL] Dev Java                      | ONSITE
			Dev Java presencial em Goiânia/GO          | ONSITE
			Java Developer (On-site)                   | ONSITE
			Java Developer onsite                      | ONSITE
			""")
	void readsTheWorkMode(String title, WorkMode expected) {
		assertThat(ApiBrTitleReader.workModeOf(title)).isEqualTo(expected);
	}

	@ParameterizedTest
	@ValueSource(strings = { "Desenvolvedor Java", "Analista de sensoriamento remoto", "Remote Sensing Analyst",
			"Técnico de acesso remoto", "Desenvolvedor de app híbrido", "Desenvolvedor Mobile Híbrido",
			"Hybrid Cloud Engineer", "Remotorizado", "" })
	void aTitleWithoutAWorkModeGivesNull(String title) {
		assertThat(ApiBrTitleReader.workModeOf(title)).isNull();
	}

	@ParameterizedTest
	@ValueSource(
			strings = { "Dev Java remoto ou presencial", "[Remoto/Híbrido] Dev Java", "Híbrido (2 dias presenciais)" })
	void aTitleWithTwoWorkModesGivesNull(String title) {
		assertThat(ApiBrTitleReader.workModeOf(title)).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = { "Dev Java (não remoto)", "Dev Java - não é remoto", "Presencial, não aceita remoto",
			"Dev Java não-presencial", "Dev Java non-remote", "Dev Java sem home office", "Remoto: não" })
	void aDeniedWorkModeGivesNull(String title) {
		assertThat(ApiBrTitleReader.workModeOf(title)).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = { "Dev Java remoto durante a pandemia", "Dev Java inicialmente remoto",
			"Dev Java presencial 2x por semana", "Dev Java semi-presencial", "Dev Java parcialmente remoto",
			"Remote-friendly Java Developer" })
	void aWorkModeThatIsOnlyPartOfTheTimeGivesNull(String title) {
		assertThat(ApiBrTitleReader.workModeOf(title)).isNull();
	}

	@Test
	void aNullTitleGivesNull() {
		assertThat(ApiBrTitleReader.levelOf(null)).isNull();
		assertThat(ApiBrTitleReader.workModeOf(null)).isNull();
	}

}
