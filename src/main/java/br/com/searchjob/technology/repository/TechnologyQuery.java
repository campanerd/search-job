package br.com.searchjob.technology.repository;

import br.com.searchjob.technology.model.Technology;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Component
@RequiredArgsConstructor
public class TechnologyQuery {

	private final TechnologyRepository repository;

	/**
	 * Tecnologias ordenadas por nome (sem diferenciar maiúsculas), até {@code limit}.
	 * {@code name} é opcional: parte do nome, sem diferenciar maiúsculas. Não ignora
	 * acentos ("acao" não acha "ação").
	 */
	@Transactional(readOnly = true)
	public List<Technology> listTechnologies(String name, int limit) {
		String part = (name == null) ? "" : name.strip();
		return this.repository.findByNameContainingIgnoreCase(part,
				PageRequest.of(0, limit, Sort.by(Sort.Order.asc("name").ignoreCase())));
	}

}
