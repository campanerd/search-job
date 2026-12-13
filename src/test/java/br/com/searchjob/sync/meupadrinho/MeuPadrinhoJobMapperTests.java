package br.com.searchjob.sync.meupadrinho;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class MeuPadrinhoJobMapperTests {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-10T12:00:00Z"), ZoneOffset.UTC);

	private final MeuPadrinhoJobMapper mapper = new MeuPadrinhoJobMapper(CLOCK);

	private static MeuPadrinhoListResponse.Item item(String level, String area, String workMode, String registeredAt,
			Boolean closed) {
		return new MeuPadrinhoListResponse.Item("AbC_12-x", "vaga-de-teste", "Vaga de Teste", "Empresa Ficticia",
				"LINKEDIN", level, area, workMode, registeredAt, closed);
	}

	@Test
	void mapsTheFieldsOfTheListItem() {
		Job job = this.mapper.toJob(item("Junior", "BACKEND", "remoto", "2026-11-09T10:30:15.123456", false));

		assertThat(job.getSource()).isEqualTo(Source.MEU_PADRINHO);
		assertThat(job.getExternalId()).isEqualTo("AbC_12-x");
		assertThat(job.getSlug()).isEqualTo("vaga-de-teste");
		assertThat(job.getTitle()).isEqualTo("Vaga de Teste");
		assertThat(job.getCompany()).isEqualTo("Empresa Ficticia");
		assertThat(job.getPlatform()).isEqualTo("LINKEDIN");
		assertThat(job.getLevel()).isEqualTo(Level.JUNIOR);
		assertThat(job.getArea()).isEqualTo(Area.BACKEND);
		assertThat(job.getWorkMode()).isEqualTo(WorkMode.REMOTE);
		assertThat(job.isActive()).isTrue();
		assertThat(job.getPublishedAt()).isEqualTo(LocalDateTime.of(2026, 11, 9, 10, 30, 15, 123_456_000));
		assertThat(job.getSyncedAt()).isEqualTo(LocalDateTime.of(2026, 11, 10, 12, 0));
	}

	@Test
	void fieldsThatOnlyTheDetailBringsStayNull() {
		Job job = this.mapper.toJob(item("Junior", "BACKEND", "remoto", "2026-11-09T10:30:15.123456", false));

		assertThat(job.getUrl()).isNull();
		assertThat(job.getDescription()).isNull();
		assertThat(job.getContractType()).isNull();
		assertThat(job.getCity()).isNull();
		assertThat(job.getState()).isNull();
		assertThat(job.getSalaryMin()).isNull();
		assertThat(job.getSalaryMax()).isNull();
	}

	@ParameterizedTest
	@CsvSource({ "Estagio,INTERN", "Junior,JUNIOR", "Pleno,MID", "Senior,SENIOR", "Especialista,SPECIALIST",
			"Techlead,TECH_LEAD", "Staff,STAFF", "Coordenador,COORDINATOR", "JUNIOR,JUNIOR", "Júnior,JUNIOR",
			"Estágio,INTERN", "Tech Lead,TECH_LEAD" })
	void mapsEveryLevel(String api, Level expected) {
		assertThat(MeuPadrinhoJobMapper.toLevel(api)).isEqualTo(expected);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "  ", "Diretor", "Trainee-xyz" })
	void unknownLevelBecomesNull(String api) {
		assertThat(MeuPadrinhoJobMapper.toLevel(api)).isNull();
	}

	@ParameterizedTest
	@CsvSource({ "QA,QA", "BACKEND,BACKEND", "FRONTEND,FRONTEND", "FULLSTACK,FULLSTACK", "MOBILE,MOBILE",
			"DEVOPS,DEVOPS", "DADOS,DATA", "CX,CX", "SECURITY,SECURITY", "IA,AI", "PRODUTO,PRODUCT",
			"backend,BACKEND" })
	void mapsEveryArea(String api, Area expected) {
		assertThat(MeuPadrinhoJobMapper.toArea(api)).isEqualTo(expected);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "GERAL", "", "ALGO_NOVO" })
	void generalAndUnknownAreaBecomeNull(String api) {
		assertThat(MeuPadrinhoJobMapper.toArea(api)).isNull();
	}

	@ParameterizedTest
	@CsvSource({ "remoto,REMOTE", "híbrido,HYBRID", "hibrido,HYBRID", "presencial,ONSITE", "Remoto,REMOTE",
			"HÍBRIDO,HYBRID", "PRESENCIAL,ONSITE" })
	void mapsEveryWorkModeIgnoringCaseAndAccent(String api, WorkMode expected) {
		assertThat(MeuPadrinhoJobMapper.toWorkMode(api)).isEqualTo(expected);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "  ", "semipresencial", "outro" })
	void nullAndUnknownWorkModeBecomeNull(String api) {
		assertThat(MeuPadrinhoJobMapper.toWorkMode(api)).isNull();
	}

	@Test
	void closedJobIsInactive() {
		assertThat(this.mapper.toJob(item("Junior", "QA", null, null, true)).isActive()).isFalse();
	}

	@Test
	void openJobIsActiveAndMissingClosedFlagCountsAsOpen() {
		assertThat(this.mapper.toJob(item("Junior", "QA", null, null, false)).isActive()).isTrue();
		assertThat(this.mapper.toJob(item("Junior", "QA", null, null, null)).isActive()).isTrue();
	}

	@Test
	void parsesDateWithFiveDigitFraction() {
		assertThat(MeuPadrinhoJobMapper.toDateTime("2026-11-09T10:30:15.12345"))
			.isEqualTo(LocalDateTime.of(2026, 11, 9, 10, 30, 15, 123_450_000));
	}

	@Test
	void parsesDateWithSixDigitFractionAndWithoutFraction() {
		assertThat(MeuPadrinhoJobMapper.toDateTime("2026-11-09T10:30:15.123456"))
			.isEqualTo(LocalDateTime.of(2026, 11, 9, 10, 30, 15, 123_456_000));
		assertThat(MeuPadrinhoJobMapper.toDateTime("2026-11-09T10:30:15"))
			.isEqualTo(LocalDateTime.of(2026, 11, 9, 10, 30, 15));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "  ", "ontem", "09/11/2026" })
	void missingOrUnreadableDateBecomesNull(String value) {
		assertThat(MeuPadrinhoJobMapper.toDateTime(value)).isNull();
	}

	@Test
	void unknownValuesNeverThrowWhenMappingTheWholeItem() {
		Job job = this.mapper.toJob(item("???", "GERAL", "semipresencial", "lixo", false));

		assertThat(job.getLevel()).isNull();
		assertThat(job.getArea()).isNull();
		assertThat(job.getWorkMode()).isNull();
		assertThat(job.getPublishedAt()).isNull();
	}

}
