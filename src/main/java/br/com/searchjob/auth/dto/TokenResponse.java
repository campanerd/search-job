package br.com.searchjob.auth.dto;

/** The refresh token never goes in the body, only in the cookie. */
public record TokenResponse(String accessToken, String tokenType, long expiresIn) {

	public static TokenResponse bearer(String accessToken, long expiresIn) {
		return new TokenResponse(accessToken, "Bearer", expiresIn);
	}

	// the request log (DEBUG) prints the response object: never the token
	@Override
	public String toString() {
		return "TokenResponse[accessToken=***, tokenType=" + this.tokenType + ", expiresIn=" + this.expiresIn + "]";
	}

}
