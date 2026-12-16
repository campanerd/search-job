package br.com.searchjob.sync.apibr;

import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Translation of the labels of an issue. Every label here is invented or generic. */
class ApiBrLabelTranslatorTests {

	private static ApiBrLabelTranslator.Traits translate(String... labels) {
		return ApiBrLabelTranslator.translate(List.of(labels));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			Júnior          | JUNIOR
			Junior          | JUNIOR
			JÚNIOR          | JUNIOR
			Level-junior    | JUNIOR
			Pleno           | MID
			Sênior          | SENIOR
			Senior          | SENIOR
			Level-sênior    | SENIOR
			👴 Senior        | SENIOR
			🧑 Júnior        | JUNIOR
			Especialista    | SPECIALIST
			Estágio         | INTERN
			Júnior/Pleno    | JUNIOR
			""")
	void seniorityLabelsAndTheirAliasesBecomeTheLevel(String label, Level expected) {
		assertThat(translate(label).level()).isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			Remoto            | REMOTE
			remoto            | REMOTE
			Remoto 100%       | REMOTE
			Home Office       | REMOTE
			Home-office       | REMOTE
			🏢 Remoto          | REMOTE
			Híbrido           | HYBRID
			Hibrido           | HYBRID
			Presencial        | ONSITE
			Presencial - Goiânia/GO | ONSITE
			""")
	void modalityLabelsAndTheirAliasesBecomeTheWorkMode(String label, WorkMode expected) {
		assertThat(translate(label).workMode()).isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			CLT   | CLT
			clt   | CLT
			PJ    | PJ
			CLT/PJ | CLT
			""")
	void contractLabelsBecomeTheContractType(String label, ContractType expected) {
		assertThat(translate(label).contractType()).isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource({ "Contrato", "Freelance", "Freelancer" })
	void contractLabelsWithoutAnEnumValueBecomeNull(String label) {
		assertThat(translate(label).contractType()).isNull();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			Java                 | Java
			java                 | Java
			Python               | Python
			Node.js              | Node.js
			NodeJS               | Node.js
			JavaScript           | JavaScript
			TypeScript           | TypeScript
			Go                   | Go
			Golang               | Go
			Scala                | Scala
			.NET                 | .NET
			ASP                  | ASP
			SQL                  | SQL
			PostgreSQL           | PostgreSQL
			Postgres             | PostgreSQL
			MySQL                | MySQL
			MongoDB              | MongoDB
			Oracle               | Oracle
			AWS                  | AWS
			GCP                  | GCP
			Azure                | Azure
			Docker               | Docker
			Kubernetes           | Kubernetes
			K8s                  | Kubernetes
			Linux                | Linux
			Windows              | Windows
			Git                  | Git
			RabbitMQ             | RabbitMQ
			CI/CD                | CI/CD
			Testes Automatizados | Testes Automatizados
			SOLID                | SOLID
			DDD                  | DDD
			Microservices        | Microservices
			Microsserviços       | Microservices
			Clean Architecture   | Clean Architecture
			Clean-Architecture   | Clean Architecture
			""")
	void technologyLabelsAndTheirAliasesBecomeCanonicalNames(String label, String expected) {
		assertThat(translate(label).technologies()).containsExactly(expected);
	}

	@Test
	void technologiesKeepTheOrderOfTheLabelsAndDropRepeats() {
		ApiBrLabelTranslator.Traits traits = translate("Python", "Java", "python", "Docker");

		assertThat(traits.technologies()).containsExactly("Python", "Java", "Docker");
	}

	@Test
	void aTechnologyLabelIsNotReadAsAnythingElse() {
		ApiBrLabelTranslator.Traits traits = translate("Go", "Java");

		assertThat(traits.level()).isNull();
		assertThat(traits.workMode()).isNull();
		assertThat(traits.contractType()).isNull();
	}

	@Test
	void allFieldsAtOnce() {
		ApiBrLabelTranslator.Traits traits = translate("Java", "Júnior", "Remoto", "CLT", "Docker");

		assertThat(traits.level()).isEqualTo(Level.JUNIOR);
		assertThat(traits.workMode()).isEqualTo(WorkMode.REMOTE);
		assertThat(traits.contractType()).isEqualTo(ContractType.CLT);
		assertThat(traits.technologies()).containsExactly("Java", "Docker");
		assertThat(traits.brokenLink()).isFalse();
	}

	@Test
	void theFirstLabelWinsWhenThereAreTwoForTheSameField() {
		ApiBrLabelTranslator.Traits traits = translate("Pleno", "Júnior", "Híbrido", "Remoto", "PJ", "CLT");

		assertThat(traits.level()).isEqualTo(Level.MID);
		assertThat(traits.workMode()).isEqualTo(WorkMode.HYBRID);
		assertThat(traits.contractType()).isEqualTo(ContractType.PJ);
	}

	@Test
	void onsiteLabelWithCityAndStateGivesThePlace() {
		ApiBrLabelTranslator.Traits traits = translate("Presencial - Goiânia/GO");

		assertThat(traits.workMode()).isEqualTo(WorkMode.ONSITE);
		assertThat(traits.city()).isEqualTo("Goiânia");
		assertThat(traits.state()).isEqualTo("GO");
	}

	@Test
	void placeAcceptsOtherSeparatorsEmojiAndLowerCaseState() {
		ApiBrLabelTranslator.Traits traits = translate("🏢 Presencial – São Paulo, sp");

		assertThat(traits.city()).isEqualTo("São Paulo");
		assertThat(traits.state()).isEqualTo("SP");
	}

	@Test
	void hybridLabelWithPlaceAlsoGivesThePlace() {
		ApiBrLabelTranslator.Traits traits = translate("Híbrido - Curitiba/PR");

		assertThat(traits.workMode()).isEqualTo(WorkMode.HYBRID);
		assertThat(traits.city()).isEqualTo("Curitiba");
		assertThat(traits.state()).isEqualTo("PR");
	}

	@Test
	void onlyAStateAfterTheWorkModeGivesJustTheState() {
		ApiBrLabelTranslator.Traits traits = translate("Presencial - MG");

		assertThat(traits.city()).isNull();
		assertThat(traits.state()).isEqualTo("MG");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			Presencial
			Presencial - 3 dias por semana
			Presencial - Lisboa/XX
			Presencial - alguns dias
			Remoto - São Paulo/SP
			""")
	void textThatIsNotARealPlaceIsNeverReadAsOne(String label) {
		ApiBrLabelTranslator.Traits traits = translate(label);

		assertThat(traits.city()).isNull();
		assertThat(traits.state()).isNull();
	}

	@ParameterizedTest
	@CsvSource({ "Link-quebrado", "Link quebrado", "🔗 Link-Quebrado" })
	void brokenLinkLabelIsFlagged(String label) {
		ApiBrLabelTranslator.Traits traits = translate(label);

		assertThat(traits.brokenLink()).isTrue();
		assertThat(traits.technologies()).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({ "Stale", "Verificada", "Formato-sugerido", "Alocado", "Remoteok.io", "Weworkremotely.com",
			"Label que ninguem conhece" })
	void ignoredAndUnknownLabelsChangeNothingAndNeverFail(String label) {
		ApiBrLabelTranslator.Traits traits = translate(label);

		assertThat(traits.level()).isNull();
		assertThat(traits.workMode()).isNull();
		assertThat(traits.contractType()).isNull();
		assertThat(traits.city()).isNull();
		assertThat(traits.state()).isNull();
		assertThat(traits.technologies()).isEmpty();
		assertThat(traits.brokenLink()).isFalse();
	}

	@Test
	void blankOrNullLabelNamesAreIgnored() {
		ApiBrLabelTranslator.Traits traits = ApiBrLabelTranslator.translate(Arrays.asList("", "   ", null));

		assertThat(traits.technologies()).isEmpty();
		assertThat(traits.level()).isNull();
	}

	@Test
	void noLabelsGiveEmptyTraits() {
		ApiBrLabelTranslator.Traits traits = ApiBrLabelTranslator.translate(List.of());

		assertThat(traits.level()).isNull();
		assertThat(traits.technologies()).isEmpty();
		assertThat(traits.brokenLink()).isFalse();
	}

	@Test
	void technologyOfFindsAliasesAndReturnsNullForOtherWords() {
		assertThat(ApiBrLabelTranslator.technologyOf("  JAVA ")).isEqualTo("Java");
		assertThat(ApiBrLabelTranslator.technologyOf("nodejs")).isEqualTo("Node.js");
		assertThat(ApiBrLabelTranslator.technologyOf("spring")).isNull();
		assertThat(ApiBrLabelTranslator.technologyOf(null)).isNull();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			React                | React
			ReactJS              | React
			React.js             | React
			React Native         | React Native
			Angular              | Angular
			Vue                  | Vue.js
			Vue.js               | Vue.js
			Next.js              | Next.js
			Spring               | Spring
			Spring Boot          | Spring Boot
			SpringBoot           | Spring Boot
			Kotlin               | Kotlin
			Flutter              | Flutter
			PHP                  | PHP
			Ruby on Rails        | Ruby on Rails
			C#                   | C#
			C++                  | C++
			Swift                | Swift
			Hibernate            | Hibernate
			JUnit                | JUnit
			Maven                | Maven
			Redis                | Redis
			Kafka                | Kafka
			SQL Server           | SQL Server
			SQL-Server           | SQL Server
			DynamoDB             | DynamoDB
			GraphQL              | GraphQL
			REST                 | REST
			HTML5                | HTML
			Terraform            | Terraform
			FastAPI              | FastAPI
			""")
	void newDictionaryAliasesBecomeCanonicalNames(String label, String expected) {
		assertThat(translate(label).technologies()).containsExactly(expected);
	}

	@Test
	void springIsNotSpringBootAndJavaIsNotJavaScript() {
		assertThat(translate("Spring").technologies()).containsExactly("Spring");
		assertThat(translate("Java", "JavaScript").technologies()).containsExactly("Java", "JavaScript");
	}

	@ParameterizedTest
	@CsvSource({ "C", "R", "Next", "Express", "API", "Shell" })
	void ambiguousLabelsAreNotTechnologies(String label) {
		ApiBrLabelTranslator.Traits traits = translate(label);

		assertThat(traits.technologies()).isEmpty();
		assertThat(traits.unmapped()).hasSize(1);
	}

	@Test
	void newTechnologyLabelsAreNotReadAsLevelModeOrContract() {
		ApiBrLabelTranslator.Traits traits = translate("Kotlin", "Swift", "Redis");

		assertThat(traits.level()).isNull();
		assertThat(traits.workMode()).isNull();
		assertThat(traits.contractType()).isNull();
	}

	@Test
	void technologyOfStillKnowsOnlyTheOldLabelsOfTheFilter() {
		assertThat(ApiBrLabelTranslator.technologyOf("kotlin")).isNull();
		assertThat(ApiBrLabelTranslator.technologyOf("react")).isNull();
		assertThat(ApiBrLabelTranslator.technologyOf("python")).isEqualTo("Python");
	}

	@Test
	void anUnknownLabelThatMatchesAnExistingTechnologyBecomesThatTechnology() {
		Map<String, String> table = ApiBrLabelTranslator.technologyIndex(List.of("Tecnologia Exemplo", "Zig Zag"));

		ApiBrLabelTranslator.Traits traits = ApiBrLabelTranslator.translate(List.of("tecnologia-exemplo", "ZIG/ZAG"),
				table);

		assertThat(traits.technologies()).containsExactly("Tecnologia Exemplo", "Zig Zag");
		assertThat(traits.unmapped()).isEmpty();
	}

	@Test
	void anUnknownLabelWithNoTechnologyInTheTableIsNotATechnologyAndIsReported() {
		Map<String, String> table = ApiBrLabelTranslator.technologyIndex(List.of("Tecnologia Exemplo"));

		ApiBrLabelTranslator.Traits traits = ApiBrLabelTranslator.translate(List.of("Outra Coisa", "outra-coisa"),
				table);

		assertThat(traits.technologies()).isEmpty();
		assertThat(traits.unmapped()).containsExactly("outra coisa");
	}

	@Test
	void aDictionaryTechnologyUsesTheSpellingOfTheTableWhenItIsThere() {
		Map<String, String> table = ApiBrLabelTranslator.technologyIndex(List.of("NodeJS"));

		assertThat(ApiBrLabelTranslator.translate(List.of("node"), table).technologies()).containsExactly("NodeJS");
	}

	@Test
	void levelModeContractAndIgnoredLabelsAreNeverReportedAsUnmapped() {
		ApiBrLabelTranslator.Traits traits = translate("Júnior", "Remoto", "CLT", "Stale", "Verificada", "Contrato",
				"Link-quebrado");

		assertThat(traits.unmapped()).isEmpty();
	}

	@Test
	void levelModeAndContractLabelsWinOverATableTechnologyWithTheSameWords() {
		Map<String, String> table = ApiBrLabelTranslator.technologyIndex(List.of("Remoto"));

		ApiBrLabelTranslator.Traits traits = ApiBrLabelTranslator.translate(List.of("Remoto"), table);

		assertThat(traits.workMode()).isEqualTo(WorkMode.REMOTE);
		assertThat(traits.technologies()).isEmpty();
	}

}
