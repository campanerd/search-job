package br.com.searchjob.sync.repository;

import br.com.searchjob.sync.model.SyncRun;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Component
@RequiredArgsConstructor
public class SyncRunQuery {

	private final SyncRunRepository repository;

	/** Newest first (same start time: the higher id first). */
	@Transactional(readOnly = true)
	public Page<SyncRun> listRuns(int page, int size) {
		return this.repository
			.findAll(PageRequest.of(page, size, Sort.by(Sort.Order.desc("startedAt"), Sort.Order.desc("id"))));
	}

	@Transactional(readOnly = true)
	public SyncRun getRun(Long id) {
		return this.repository.findById(id)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Sync run " + id + " not found"));
	}

}
