package br.com.searchjob.job.model;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "job")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Job {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20, updatable = false)
	private Source source;

	@Column(nullable = false, length = 50, updatable = false)
	private String externalId;

	@Column(length = 255)
	private String slug;

	@Column(nullable = false, length = 255)
	private String title;

	@Column(length = 255)
	private String company;

	@Column(length = 50)
	private String platform;

	@Column(length = 1000)
	private String url;

	@Column(columnDefinition = "TEXT")
	private String description;

	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	private Level level;

	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	private Area area;

	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	private WorkMode workMode;

	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	private ContractType contractType;

	@Column(length = 100)
	private String city;

	@Column(length = 100)
	private String state;

	private Integer salaryMin;

	private Integer salaryMax;

	private LocalDateTime publishedAt;

	@Column(nullable = false)
	private boolean active;

	@Column(nullable = false)
	private LocalDateTime syncedAt;

	@Builder
	public Job(Source source, String externalId, String slug, String title, String company, String platform, String url,
			String description, Level level, Area area, WorkMode workMode, ContractType contractType, String city,
			String state, Integer salaryMin, Integer salaryMax, LocalDateTime publishedAt, boolean active,
			LocalDateTime syncedAt) {
		this.source = source;
		this.externalId = externalId;
		this.slug = slug;
		this.title = title;
		this.company = company;
		this.platform = platform;
		this.url = url;
		this.description = description;
		this.level = level;
		this.area = area;
		this.workMode = workMode;
		this.contractType = contractType;
		this.city = city;
		this.state = state;
		this.salaryMin = salaryMin;
		this.salaryMax = salaryMax;
		this.publishedAt = publishedAt;
		this.active = active;
		this.syncedAt = syncedAt;
	}

	/**
	 * Records that a sync saw this job again: refreshes {@code syncedAt} and takes the
	 * open/closed situation the source reports now. Nothing else changes.
	 * @return true if the job was active and became inactive
	 */
	public boolean markSeen(LocalDateTime now, boolean active) {
		boolean deactivated = this.active && !active;
		this.syncedAt = now;
		this.active = active;
		return deactivated;
	}

	/**
	 * Takes what the detail of the job gave. The description is always set (an empty text
	 * means "the source has none", so the job is not asked about again). The link
	 * replaces the current one only when the detail has one; city, state and contract
	 * type only fill what is still empty, so the list data is never overwritten.
	 */
	public void applyDetails(String description, String url, String city, String state, ContractType contractType) {
		this.description = (description == null) ? "" : description;
		if (url != null) {
			this.url = url;
		}
		if (this.city == null && this.state == null) {
			this.city = city;
			this.state = state;
		}
		if (this.contractType == null) {
			this.contractType = contractType;
		}
	}

	/**
	 * Fills the level and the work mode that are still empty; a value the job already has
	 * is never replaced.
	 * @return true if something was filled
	 */
	public boolean fillMissing(Level level, WorkMode workMode) {
		boolean fillsLevel = this.level == null && level != null;
		boolean fillsWorkMode = this.workMode == null && workMode != null;
		if (fillsLevel) {
			this.level = level;
		}
		if (fillsWorkMode) {
			this.workMode = workMode;
		}
		return fillsLevel || fillsWorkMode;
	}

	/**
	 * Closes the job (a check found that the source no longer takes applications).
	 * @return true if the job was active and became inactive
	 */
	public boolean close() {
		boolean wasActive = this.active;
		this.active = false;
		return wasActive;
	}

}
