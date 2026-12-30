package br.com.searchjob.config;

import br.com.searchjob.auth.config.SyncTokenAuthorizationManager;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

/**
 * Every endpoint needs the access token (bearerAuth) unless it says otherwise; the ones
 * that start a sync need the service token (syncToken) or a DEV or ADMIN login.
 */
@Configuration
@OpenAPIDefinition(
		info = @Info(title = "search-job API", version = "v1",
				description = "Registration of search profiles to filter IT job openings."),
		security = @SecurityRequirement(name = OpenApiConfig.BEARER))
@SecurityScheme(name = OpenApiConfig.BEARER, type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT",
		description = "Access token from Log in or Refresh session")
@SecurityScheme(name = OpenApiConfig.SYNC_TOKEN, type = SecuritySchemeType.APIKEY, in = SecuritySchemeIn.HEADER,
		paramName = SyncTokenAuthorizationManager.HEADER, description = "Service token (SYNC_TOKEN)")
public class OpenApiConfig {

	public static final String BEARER = "bearerAuth";

	public static final String SYNC_TOKEN = "syncToken";

}
