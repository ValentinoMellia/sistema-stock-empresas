package com.stockempresas;

import java.io.IOException;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.Map;

import tools.jackson.databind.json.JsonMapper;

/** Behaves like the screen: keeps the cookies and repeats XSRF-TOKEN in the header. */
public class Browser {

	private static final JsonMapper JSON = new JsonMapper();

	private final CookieManager cookies = new CookieManager();

	private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();

	private final String server;

	public Browser(int port) {
		this.server = "http://localhost:" + port;
	}

	public Answer signIn(String email, String password) {
		if (cookie("XSRF-TOKEN") == null) {
			get("/api/v1/session");
		}
		return send("POST", "/api/v1/session", JSON.writeValueAsString(Map.of("email", email, "password", password)));
	}

	public Answer get(String path) {
		return send("GET", path, "");
	}

	public Answer send(String method, String path, String json) {
		return send(withToken(request(method, path, json)));
	}

	public Answer sendAs(String contentType, String method, String path, String body) {
		return send(withToken(request(method, path, body).setHeader("Content-Type", contentType)));
	}

	public Answer sendWithHeader(String name, String value, String method, String path, String json) {
		return send(withToken(request(method, path, json).header(name, value)));
	}

	public Answer sendWithoutCsrf(String method, String path, String json) {
		return send(request(method, path, json));
	}

	public String cookie(String name) {
		return cookies.getCookieStore().getCookies().stream().filter(cookie -> cookie.getName().equals(name))
			.map(HttpCookie::getValue).findFirst().orElse(null);
	}

	public void setSession(String id) {
		HttpCookie cookie = new HttpCookie("JSESSIONID", id);
		cookie.setPath("/");
		cookie.setVersion(0);
		cookies.getCookieStore().add(URI.create(server), cookie);
	}

	private HttpRequest.Builder withToken(HttpRequest.Builder request) {
		String token = cookie("XSRF-TOKEN");
		return token == null ? request : request.header("X-XSRF-TOKEN", token);
	}

	private HttpRequest.Builder request(String method, String path, String json) {
		return HttpRequest.newBuilder(URI.create(server + path)).header("Content-Type", "application/json")
			.method(method, BodyPublishers.ofString(json));
	}

	private Answer send(HttpRequest.Builder request) {
		try {
			return new Answer(client.send(request.build(), BodyHandlers.ofString()));
		}
		catch (IOException | InterruptedException ex) {
			throw new IllegalStateException(ex);
		}
	}

	public record Answer(HttpResponse<String> response) {

		public int status() {
			return response.statusCode();
		}

		@SuppressWarnings("unchecked")
		public Map<String, Object> body() {
			return JSON.readValue(response.body(), Map.class);
		}

		/** Status and code together, such as "401 BAD_CREDENTIALS". */
		public String error() {
			return status() + " " + body().get("code");
		}

	}

}
