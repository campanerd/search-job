package br.com.searchjob.sync.itjobs;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.ContractType;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ItJobsJobMapperTests {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-10T12:00:00Z"), ZoneOffset.UTC);

	private final ItJobsJobMapper mapper = new ItJobsJobMapper(CLOCK);

	private static ItJobsResponse.Item item(String workModel, List<ItJobsResponse.Named> contracts,
			List<ItJobsResponse.Named> locations, String publishedAt) {
		return new ItJobsResponse.Item("127166", new ItJobsResponse.Company("Empresa Ficticia"),
				"  Programador Java de Teste ", "<p>Descricao inventada</p>", workModel, contracts, locations,
				publishedAt, "programador-java-de-teste",
				"https://www.itjobs.pt/oferta/127166/programador-java-de-teste");
	}

	private static ItJobsResponse.Named named(String id, String name) {
		return new ItJobsResponse.Named(id, name);
	}

	private static ItJobsResponse.Item typical() {
		return item("1", List.of(named("2", "Contrato sem termo")), List.of(named("14", "Lisboa")),
				"2026-11-09 10:28:33");
	}

	@Test
	void mapsTheFieldsOfTheListItem() {
		Job job = this.mapper.toJob(typical());

		assertThat(job.getSource()).isEqualTo(Source.ITJOBS);
		assertThat(job.getExternalId()).isEqualTo("127166");
		assertThat(job.getSlug()).isEqualTo("programador-java-de-teste");
		assertThat(job.getTitle()).isEqualTo("Programador Java de Teste");
		assertThat(job.getCompany()).isEqualTo("Empresa Ficticia");
		assertThat(job.getPlatform()).isEqualTo("ITJOBS");
		assertThat(job.getUrl()).isEqualTo("https://www.itjobs.pt/oferta/127166/programador-java-de-teste");
		assertThat(job.getDescription()).isEqualTo("<p>Descricao inventada</p>");
		assertThat(job.getWorkMode()).isEqualTo(WorkMode.REMOTE);
		assertThat(job.getContractType()).isEqualTo(ContractType.CLT);
		assertThat(job.getCity()).isEqualTo("Lisboa");
		assertThat(job.getPublishedAt()).isEqualTo(LocalDateTime.of(2026, 11, 9, 10, 28, 33));
		assertThat(job.isActive()).isTrue();
		assertThat(job.getSyncedAt()).isEqualTo(LocalDateTime.of(2026, 11, 10, 12, 0));
	}

	@Test
	void fieldsThatItJobsDoesNotSayStayNull() {
		Job job = this.mapper.toJob(typical());

		assertThat(job.getLevel()).isNull();
		assertThat(job.getArea()).isNull();
		assertThat(job.getState()).isNull();
	}

	@Test
	void salaryStaysNullBecauseTheTableHasNoCurrencyOrPeriod() {
		Job job = this.mapper.toJob(typical());

		assertThat(job.getSalaryMin()).isNull();
		assertThat(job.getSalaryMax()).isNull();
	}

	@Test
	void itemWithoutOptionalFieldsBecomesAJobWithNulls() {
		Job job = this.mapper
			.toJob(new ItJobsResponse.Item("9", null, "Vaga", null, null, null, null, null, null, null));

		assertThat(job.getExternalId()).isEqualTo("9");
		assertThat(job.getTitle()).isEqualTo("Vaga");
		assertThat(job.getCompany()).isNull();
		assertThat(job.getDescription()).isNull();
		assertThat(job.getWorkMode()).isNull();
		assertThat(job.getContractType()).isNull();
		assertThat(job.getCity()).isNull();
		assertThat(job.getPublishedAt()).isNull();
		assertThat(job.getUrl()).isNull();
		assertThat(job.getSlug()).isNull();
	}

	@ParameterizedTest
	@CsvSource({ "0,ONSITE", "1,REMOTE", "2,HYBRID", "' 1 ',REMOTE" })
	void workModelFollowsTheAppendixOfTheDocumentation(String value, WorkMode expected) {
		assertThat(ItJobsJobMapper.toWorkMode(value)).isEqualTo(expected);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "3", "-1", "remoto" })
	void unknownWorkModelBecomesNull(String value) {
		assertThat(ItJobsJobMapper.toWorkMode(value)).isNull();
	}

	@ParameterizedTest
	@CsvSource({ "1,CLT", "2,CLT", "4,PJ" })
	void contractFollowsTheAppendixOfTheDocumentation(String id, ContractType expected) {
		assertThat(ItJobsJobMapper.toContractType(id)).isEqualTo(expected);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "3", "5", "99" })
	void internshipsAndUnknownContractsBecomeNull(String id) {
		assertThat(ItJobsJobMapper.toContractType(id)).isNull();
	}

	@Test
	void firstContractWithAnEquivalentWins() {
		List<ItJobsResponse.Named> contracts = List.of(named("3", "Estágio profissional"),
				named("4", "Prestação de Serviços"), named("1", "Contrato a termo"));

		assertThat(ItJobsJobMapper.toContractType(contracts)).isEqualTo(ContractType.PJ);
		assertThat(ItJobsJobMapper.toContractType(List.<ItJobsResponse.Named>of())).isNull();
		assertThat(ItJobsJobMapper.toContractType((List<ItJobsResponse.Named>) null)).isNull();
	}

	@Test
	void contractIdsOfTheApiFilter() {
		assertThat(ItJobsJobMapper.contractIds(ContractType.CLT)).containsExactly("1", "2");
		assertThat(ItJobsJobMapper.contractIds(ContractType.PJ)).containsExactly("4");
	}

	@Test
	void cityIsTheFirstLocationAndInternationalIsNotAPlace() {
		assertThat(ItJobsJobMapper.toCity(List.of(named("18", "Porto"), named("14", "Lisboa")))).isEqualTo("Porto");
		assertThat(ItJobsJobMapper.toCity(List.of(named("29", "International")))).isNull();
		assertThat(ItJobsJobMapper.toCity(List.of(named("14", " "), named("18", "Porto")))).isEqualTo("Porto");
		assertThat(ItJobsJobMapper.toCity(List.of())).isNull();
		assertThat(ItJobsJobMapper.toCity(null)).isNull();
	}

	@Test
	void publishedAtAcceptsTheDocumentedFormatAndIsoAndIgnoresGarbage() {
		LocalDateTime expected = LocalDateTime.of(2015, 6, 23, 10, 28, 33);

		assertThat(ItJobsJobMapper.toDateTime("2015-06-23 10:28:33")).isEqualTo(expected);
		assertThat(ItJobsJobMapper.toDateTime("2015-06-23T10:28:33")).isEqualTo(expected);
		assertThat(ItJobsJobMapper.toDateTime("ontem")).isNull();
		assertThat(ItJobsJobMapper.toDateTime(" ")).isNull();
		assertThat(ItJobsJobMapper.toDateTime(null)).isNull();
	}

	@Test
	void longTextsAreCutToTheColumnSize() {
		ItJobsResponse.Item longItem = new ItJobsResponse.Item("1", new ItJobsResponse.Company("E".repeat(300)),
				"T".repeat(300), null, null, null, List.of(named("14", "L".repeat(150))), null, "s".repeat(300),
				"https://www.itjobs.pt/" + "u".repeat(1100));

		Job job = this.mapper.toJob(longItem);

		assertThat(job.getTitle()).hasSize(255);
		assertThat(job.getCompany()).hasSize(255);
		assertThat(job.getSlug()).hasSize(255);
		assertThat(job.getUrl()).hasSize(1000);
		assertThat(job.getCity()).hasSize(100);
	}

}
