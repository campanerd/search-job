package br.com.searchjob.user.repository;

import br.com.searchjob.user.model.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

	boolean existsByNameIgnoreCase(String name);

	boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);

	boolean existsByEmailIgnoreCase(String email);

	Optional<User> findByEmailIgnoreCase(String email);

	Optional<User> findByGoogleSubject(String googleSubject);

	/** Locks the rows, always in the same order, so two changes at the same time wait. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	List<User> findByIdInOrderById(Collection<Long> ids);

}
