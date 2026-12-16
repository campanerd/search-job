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

	@Test
	void himalayasLinkIsTheSlugWhenItIsAWebAddress() {
		assertThat(
				JobLinks.siteLink(Source.HIMALAYAS, "id1", "https://himalayas.app/companies/empresa/jobs/dev-java-1"))
			.isEqualTo("https://himalayas.app/companies/empresa/jobs/dev-java-1");
		assertThat(JobLinks.siteLink(Source.HIMALAYAS, "id1", "HTTP://exemplo.invalid/vaga"))
			.isEqualTo("HTTP://exemplo.invalid/vaga");
	}

	@Test
	void himalayasLinkComesFromTheJobToo() {
		Job job = Job.builder()
			.source(Source.HIMALAYAS)
			.externalId("g1")
			.slug("https://himalayas.app/companies/empresa/jobs/dev-java-1")
			.build();

		assertThat(JobLinks.siteLink(job)).isEqualTo("https://himalayas.app/companies/empresa/jobs/dev-java-1");
	}

	@Test
	void himalayasHasNoLinkWhenTheSlugIsMissingOrIsNotAWebAddress() {
		assertThat(JobLinks.siteLink(Source.HIMALAYAS, "id1", null)).isNull();
		assertThat(JobLinks.siteLink(Source.HIMALAYAS, "id1", " ")).isNull();
		assertThat(JobLinks.siteLink(Source.HIMALAYAS, "id1", "dev-java-1")).isNull();
		assertThat(JobLinks.siteLink(Source.HIMALAYAS, "id1", "javascript:alert(1)")).isNull();
		assertThat(JobLinks.siteLink(Source.HIMALAYAS, "id1", "ftp://exemplo.invalid/vaga")).isNull();
	}

	@Test
	void himalayasLinkDoesNotNeedTheExternalId() {
		assertThat(JobLinks.siteLink(Source.HIMALAYAS, null, "https://himalayas.app/jobs/1"))
			.isEqualTo("https://himalayas.app/jobs/1");
	}

	@Test
	void freehireLinkIsTheSiteAddressPlusTheSlug() {
		assertThat(JobLinks.siteLink(Source.FREEHIRE, "dev-java-junior-ab12", "dev-java-junior-ab12-empresa-ficticia"))
			.isEqualTo("https://freehire.me/jobs/dev-java-junior-ab12-empresa-ficticia");
	}

	@Test
	void freehireLinkComesFromTheJobAndDoesNotNeedTheExternalId() {
		Job job = Job.builder().source(Source.FREEHIRE).externalId("sha:abc").slug("dev-java-1").build();

		assertThat(JobLinks.siteLink(job)).isEqualTo(JobLinks.FREEHIRE_JOB_URL + "dev-java-1");
		assertThat(JobLinks.siteLink(Source.FREEHIRE, null, "dev-java-1"))
			.isEqualTo("https://freehire.me/jobs/dev-java-1");
	}

	@Test
	void freehireHasNoLinkWithoutTheSlug() {
		assertThat(JobLinks.siteLink(Source.FREEHIRE, "id1", null)).isNull();
		assertThat(JobLinks.siteLink(Source.FREEHIRE, "id1", "")).isNull();
		assertThat(JobLinks.siteLink(Source.FREEHIRE, "id1", "   ")).isNull();
	}

	@Test
	void freehireHasNoLinkWhenTheSlugHasCharactersOutsideLettersDigitsHyphenAndUnderscore() {
		assertThat(JobLinks.siteLink(Source.FREEHIRE, "id1", "../admin")).isNull();
		assertThat(JobLinks.siteLink(Source.FREEHIRE, "id1", "vaga?x=1")).isNull();
		assertThat(JobLinks.siteLink(Source.FREEHIRE, "id1", "vaga#topo")).isNull();
		assertThat(JobLinks.siteLink(Source.FREEHIRE, "id1", "vaga java")).isNull();
		assertThat(JobLinks.siteLink(Source.FREEHIRE, "id1", "vaga/outra")).isNull();
		assertThat(JobLinks.siteLink(Source.FREEHIRE, "id1", "vaga\n")).isNull();
		assertThat(JobLinks.siteLink(Source.FREEHIRE, "id1", "Dev_Java-1"))
			.isEqualTo("https://freehire.me/jobs/Dev_Java-1");
	}

	@Test
	void otherSourcesHaveNoLinkEvenWithAWebAddressInTheSlug() {
		assertThat(JobLinks.siteLink(Source.ITJOBS, "1", "https://exemplo.invalid/vaga")).isNull();
		assertThat(JobLinks.siteLink(Source.API_BR, "1", "https://exemplo.invalid/vaga")).isNull();
	}

}
