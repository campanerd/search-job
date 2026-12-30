package br.com.searchjob.auth.repository;

import br.com.searchjob.auth.model.RefreshToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

	/**
	 * Locks the row: two refreshes with the same token at the same time cannot both
	 * rotate it.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<RefreshToken> findByTokenHash(String tokenHash);

	@Modifying
	@Query("update RefreshToken t set t.revokedAt = :now where t.familyId = :familyId and t.revokedAt is null")
	int revokeFamily(@Param("familyId") String familyId, @Param("now") LocalDateTime now);

	/** Ends every session of the user. */
	@Modifying
	@Query("update RefreshToken t set t.revokedAt = :now where t.userId = :userId and t.revokedAt is null")
	int revokeAll(@Param("userId") Long userId, @Param("now") LocalDateTime now);

	@Modifying
	@Query("delete from RefreshToken t where t.userId = :userId and t.expiresAt < :now")
	int deleteExpired(@Param("userId") Long userId, @Param("now") LocalDateTime now);

}
