package br.com.searchjob.auth.dto;

/**
 * The same token of Log in. {@code passwordRemoved}: the account had a password and it no
 * longer works.
 */
public record GoogleLoginResponse(String accessToken, String tokenType, long expiresIn, boolean passwordRemoved) {

	// the request log (DEBUG) prints the response object: never the token
	@Override
	public String toString() {
		return "GoogleLoginResponse[accessToken=***, passwordRemoved=" + this.passwordRemoved + "]";
	}

}
