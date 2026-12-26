package com.stockempresas.account;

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
class Browser {

	private static final JsonMapper JSON = new JsonMapper();

	private final CookieManager cookies = new CookieManager();

	private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();

	private final String server;

	Browser(int port) {
		this.server = "http://localhost:" + port;
	}

	Answer signIn(String email, String password) {
		if (cookie("XSRF-TOKEN") == null) {
			get("/api/v1/session");
		}
		return send("POST", "/api/v1/session", JSON.writeValueAsString(Map.of("email", email, "password", password)));
	}

	Answer get(String path) {
		return send("GET", path, "");
	}

	Answer send(String method, String path, String json) {
		String token = cookie("XSRF-TOKEN");
		return send(token == null ? request(method, path, json)
				: request(method, path, json).header("X-XSRF-TOKEN", token));
	}

	Answer sendWithoutCsrf(String method, String path, String json) {
		return send(request(method, path, json));
	}

	String cookie(String name) {
		return cookies.getCookieStore().getCookies().stream().filter(cookie -> cookie.getName().equals(name))
			.map(HttpCookie::getValue).findFirst().orElse(null);
	}

	void setSession(String id) {
		HttpCookie cookie = new HttpCookie("JSESSIONID", id);
		cookie.setPath("/");
		cookie.setVersion(0);
		cookies.getCookieStore().add(URI.create(server), cookie);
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

	record Answer(HttpResponse<String> response) {

		int status() {
			return response.statusCode();
		}

		@SuppressWarnings("unchecked")
		Map<String, Object> body() {
			return JSON.readValue(response.body(), Map.class);
		}

		/** Status and code together, such as "401 BAD_CREDENTIALS". */
		String error() {
			return status() + " " + body().get("code");
		}

	}

}
