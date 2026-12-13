package br.com.searchjob.job;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JobLinksTests {

	@Test
	void buildsTheMeuPadrinhoLinkFromTheExternalIdAndTheSlug() {
		assertThat(JobLinks.siteLink(Source.MEU_PADRINHO, "Ab12_xY-", "analista-de-testes-junior"))
			.isEqualTo("https://meupadrinho.com.br/vaga/Ab12_xY--analista-de-testes-junior");
	}

	@Test
	void buildsTheLinkFromAJob() {
		Job job = Job.builder().source(Source.MEU_PADRINHO).externalId("Ab12Cd34").slug("dev-java").build();

		assertThat(JobLinks.siteLink(job)).isEqualTo(JobLinks.MEU_PADRINHO_JOB_URL + "Ab12Cd34-dev-java");
	}

	@Test
	void hasNoLinkWithoutTheSlug() {
		assertThat(JobLinks.siteLink(Source.MEU_PADRINHO, "Ab12Cd34", null)).isNull();
		assertThat(JobLinks.siteLink(Source.MEU_PADRINHO, "Ab12Cd34", "  ")).isNull();
	}

	@Test
	void hasNoLinkWithoutTheExternalId() {
		assertThat(JobLinks.siteLink(Source.MEU_PADRINHO, null, "dev-java")).isNull();
		assertThat(JobLinks.siteLink(Source.MEU_PADRINHO, "", "dev-java")).isNull();
	}

	@Test
	void hasNoLinkWhenTheSourceIsUnknown() {
		assertThat(JobLinks.siteLink(null, "Ab12Cd34", "dev-java")).isNull();
	}

}
