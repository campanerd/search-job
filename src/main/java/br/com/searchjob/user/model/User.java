package br.com.searchjob.user.model;

import br.com.searchjob.user.enums.Role;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(name = "app_user")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 100)
	private String name;

	@Column(columnDefinition = "TEXT")
	private String about;

	// null only for users created before login: they cannot log in
	@Column(length = 254)
	private String email;

	// BCrypt hash; the password itself is never stored. Null for who only uses Google
	@Column(length = 100)
	private String passwordHash;

	// id of the Google account; null until the first login with Google
	private String googleSubject;

	// whether the person proved to own the e-mail (Google, or the password reset link)
	@Column(nullable = false)
	private boolean emailVerified;

	// changed only by an ADMIN (the first one, by hand in the database), never by the
	// sign-up
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private Role role = Role.USER;

	@CreationTimestamp
	private LocalDateTime createdAt;

	@UpdateTimestamp
	private LocalDateTime updatedAt;

	public User(String name) {
		this.name = name;
	}

	public User(String name, String email, String passwordHash) {
		this.name = name;
		this.email = email;
		this.passwordHash = passwordHash;
	}

	public void rename(String name) {
		this.name = name;
	}

	public void linkGoogle(String googleSubject) {
		this.googleSubject = googleSubject;
	}

	public void verifyEmail() {
		this.emailVerified = true;
	}

	public void changePasswordHash(String passwordHash) {
		this.passwordHash = passwordHash;
	}

	public void changeRole(Role role) {
		this.role = role;
	}

	public void changeAbout(String about) {
		this.about = about;
	}

}
