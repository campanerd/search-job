package br.com.searchjob.auth.model;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * A refresh token. Only the SHA-256 hash is stored; the token itself lives in the browser
 * cookie. Every use revokes it and creates a new one in the same family.
 */
@Entity
@Table(name = "refresh_token")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefreshToken {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false)
	private Long userId;

	@Column(nullable = false, length = 64)
	private String tokenHash;

	@Column(nullable = false, length = 36)
	private String familyId;

	@Column(nullable = false)
	private LocalDateTime expiresAt;

	private LocalDateTime revokedAt;

	@CreationTimestamp
	private LocalDateTime createdAt;

	public RefreshToken(Long userId, String tokenHash, String familyId, LocalDateTime expiresAt) {
		this.userId = userId;
		this.tokenHash = tokenHash;
		this.familyId = familyId;
		this.expiresAt = expiresAt;
	}

	public boolean isRevoked() {
		return this.revokedAt != null;
	}

	public boolean isExpired(LocalDateTime now) {
		return !now.isBefore(this.expiresAt);
	}

	public void revoke(LocalDateTime now) {
		this.revokedAt = now;
	}

}
