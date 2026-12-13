package br.com.searchjob.sync.model;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * One search the robot makes on a job source: a source plus a filter, identified by its
 * normalized key (see {@link br.com.searchjob.sync.SearchKeys}). It also records when the
 * search ran for the last time.
 */
@Entity
@Table(name = "search")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Search {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(columnDefinition = "INTEGER")
	private Long id;

	@Column(nullable = false, length = 500, updatable = false)
	private String queryKey;

	private LocalDateTime lastRunAt;

	public Search(String queryKey) {
		this.queryKey = queryKey;
	}

	/**
	 * Records that the search ran at the given moment (the caller provides the clock).
	 */
	public void markRun(LocalDateTime now) {
		this.lastRunAt = now;
	}

}
