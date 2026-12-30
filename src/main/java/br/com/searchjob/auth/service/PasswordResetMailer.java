package br.com.searchjob.auth.service;

import br.com.searchjob.auth.config.AuthProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Sends the link of "forgot my password". It is off until there is an SMTP server
 * (SPRING_MAIL_HOST), a sender (MAIL_FROM) and the address of the front (PUBLIC_URL).
 */
@Component
public class PasswordResetMailer {

	private final JavaMailSender sender;

	private final AuthProperties.PasswordReset settings;

	public PasswordResetMailer(ObjectProvider<JavaMailSender> sender, AuthProperties properties) {
		this.sender = sender.getIfAvailable();
		this.settings = properties.passwordReset();
	}

	public boolean enabled() {
		return this.sender != null && !this.settings.from().isBlank() && !this.settings.publicUrl().isBlank();
	}

	/**
	 * The token goes after the #: the browser does not send that part to any server, so
	 * it stays out of access logs and of the Referer header. The message has no text of
	 * the account (the name): someone could sign up with the e-mail of another person to
	 * send them a message through us.
	 */
	void send(String email, String token) {
		String link = this.settings.publicUrl().replaceAll("/+$", "") + "/nova-senha#token=" + token;
		SimpleMailMessage message = new SimpleMailMessage();
		message.setFrom(this.settings.from());
		message.setTo(email);
		message.setSubject("rumo: crie uma nova senha");
		message.setText("""
				Olá!

				Recebemos um pedido para criar uma nova senha no rumo. Abra o link abaixo em até %s:

				%s

				O link funciona uma vez só. Se não foi você que pediu, ignore este e-mail: a sua senha continua a mesma.
				""".formatted(minutes(this.settings.ttl()), link));
		this.sender.send(message);
	}

	private static String minutes(Duration ttl) {
		return ttl.toMinutes() + " minutos";
	}

}
