package br.com.searchjob.sync.meupadrinho;

import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.sync.JobDetails;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MeuPadrinhoDetailMapperTests {

	@Test
	void validPlaceGivesCityAndState() {
		assertThat(MeuPadrinhoDetailMapper.toPlace("Santa Luzia, MG")).containsExactly("Santa Luzia", "MG");
		assertThat(MeuPadrinhoDetailMapper.toPlace("  são paulo ,sp ")).containsExactly("são paulo", "SP");
		assertThat(MeuPadrinhoDetailMapper.toPlace("Cidade, Com Virgula, RJ")).containsExactly("Cidade, Com Virgula",
				"RJ");
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "Remoto", "Lisboa, Portugal", "Porto, XX", ", MG", "Santa Luzia,", "Santa Luzia MG" })
	void placeWithoutARealStateGivesNothing(String place) {
		assertThat(MeuPadrinhoDetailMapper.toPlace(place)).containsExactly(null, null);
	}

	@Test
	void cityLongerThanTheColumnIsDropped() {
		assertThat(MeuPadrinhoDetailMapper.toPlace("a".repeat(101) + ", MG")).containsExactly(null, null);
	}

	@Test
	void contractTypeOnlyWhenItIsClOrPj() {
		assertThat(MeuPadrinhoDetailMapper.toContractType("CLT")).isEqualTo(ContractType.CLT);
		assertThat(MeuPadrinhoDetailMapper.toContractType(" pj ")).isEqualTo(ContractType.PJ);
		assertThat(MeuPadrinhoDetailMapper.toContractType("Estágio")).isNull();
		assertThat(MeuPadrinhoDetailMapper.toContractType("")).isNull();
		assertThat(MeuPadrinhoDetailMapper.toContractType(null)).isNull();
	}

	@Test
	void linkOnlyWhenItIsAnAbsoluteWebAddress() {
		assertThat(MeuPadrinhoDetailMapper.toLink(" https://x.example/a?b=1 ")).isEqualTo("https://x.example/a?b=1");
		assertThat(MeuPadrinhoDetailMapper.toLink("http://x.example")).isEqualTo("http://x.example");
		assertThat(MeuPadrinhoDetailMapper.toLink("javascript:alert(1)")).isNull();
		assertThat(MeuPadrinhoDetailMapper.toLink("ftp://x.example")).isNull();
		assertThat(MeuPadrinhoDetailMapper.toLink("/so/o/caminho")).isNull();
		assertThat(MeuPadrinhoDetailMapper.toLink("https://x.example/ com espaco")).isNull();
		assertThat(MeuPadrinhoDetailMapper.toLink("https://x.example/" + "a".repeat(1000))).isNull();
		assertThat(MeuPadrinhoDetailMapper.toLink(" ")).isNull();
		assertThat(MeuPadrinhoDetailMapper.toLink(null)).isNull();
	}

	@Test
	void descriptionIsTrimmedAndCapped() {
		assertThat(MeuPadrinhoDetailMapper.toDescription("  texto  ")).isEqualTo("texto");
		assertThat(MeuPadrinhoDetailMapper.toDescription("   ")).isNull();
		assertThat(MeuPadrinhoDetailMapper.toDescription(null)).isNull();
		assertThat(MeuPadrinhoDetailMapper.toDescription("a".repeat(MeuPadrinhoDetailMapper.MAX_DESCRIPTION + 10)))
			.hasSize(MeuPadrinhoDetailMapper.MAX_DESCRIPTION);
	}

	@Test
	void emptyDetailGivesEmptyDetails() {
		JobDetails details = MeuPadrinhoDetailMapper
			.toDetails(new MeuPadrinhoDetailResponse.Detail(null, null, null, null, null), null);

		assertThat(details.description()).isNull();
		assertThat(details.url()).isNull();
		assertThat(details.city()).isNull();
		assertThat(details.state()).isNull();
		assertThat(details.contractType()).isNull();
		assertThat(details.technologies()).isEmpty();
	}

	@Test
	void technologiesAreTrimmedAndBlankOnesDropped() {
		JobDetails details = MeuPadrinhoDetailMapper.toDetails(
				new MeuPadrinhoDetailResponse.Detail(null, null, null, null, null),
				java.util.Arrays.asList(" Java ", null, "  ", "SQL"));

		assertThat(details.technologies()).isEqualTo(List.of("Java", "SQL"));
	}

}
