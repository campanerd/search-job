package br.com.searchjob.ai.client;

/**
 * One call to the model: a system message (the rules), a user message (the task and the
 * delimited untrusted texts) and whether the answer must be a JSON object.
 */
public record AiRequest(String system, String user, boolean json) {
}
