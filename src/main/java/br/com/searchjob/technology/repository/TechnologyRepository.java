package br.com.searchjob.technology.repository;

import br.com.searchjob.technology.model.Technology;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TechnologyRepository extends JpaRepository<Technology, Long> {

	Optional<Technology> findByNameIgnoreCase(String name);

	/**
	 * Tecnologias cujo nome contém o texto, na ordem e no limite do {@code pageable}.
	 * Texto vazio traz todas. Não ignora acentos ("acao" não acha "ação").
	 */
	List<Technology> findByNameContainingIgnoreCase(String name, Pageable pageable);

}
