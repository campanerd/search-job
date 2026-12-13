package br.com.searchjob.job.dto;

import br.com.searchjob.job.JobLinks;
import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Detalhe da vaga: os campos de {@link JobResponse} mais as tecnologias (nomes, ordenados
 * sem diferenciar maiúsculas) e o link da vaga no site da fonte ({@code null} se não for
 * possível montar).
 */
// @formatter:off
public record JobDetailResponse(

		Long id,
		Source source,
		String externalId,
		String slug,
		String title,
		String company,
		String platform,
		String url,
		String description,
		Level level,
		Area area,
		WorkMode workMode,
		ContractType contractType,
		String city,
		String state,
		Integer salaryMin,
		Integer salaryMax,
		LocalDateTime publishedAt,
		boolean active,
		LocalDateTime syncedAt,
		List<String> technologies,
		String siteLink

) {

	public static JobDetailResponse from(Job job, List<String> technologies) {
		return new JobDetailResponse(job.getId(), job.getSource(), job.getExternalId(), job.getSlug(), job.getTitle(),
				job.getCompany(), job.getPlatform(), job.getUrl(), job.getDescription(), job.getLevel(), job.getArea(),
				job.getWorkMode(), job.getContractType(), job.getCity(), job.getState(), job.getSalaryMin(),
				job.getSalaryMax(), job.getPublishedAt(), job.isActive(), job.getSyncedAt(), technologies,
				JobLinks.siteLink(job));
	}

}
// @formatter:on
