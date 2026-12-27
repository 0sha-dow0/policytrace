package com.policytrace;

import java.io.IOException;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Behaves like the browser and our frontend, over real HTTP: keeps cookies, drops the ones the server
 * deletes, and sends the XSRF-TOKEN cookie back as a header on each POST. It sends Secure cookies over plain
 * http, because the tests have no TLS.
 */
public class TestBrowser {

	private final HttpClient http = HttpClient.newHttpClient();

	private final String root;

	private final Map<String, String> cookies = new TreeMap<>();

	public TestBrowser(int port) {
		this.root = "http://localhost:" + port;
	}

	/** A second tab: the same cookies, usable from another thread. */
	public TestBrowser(TestBrowser other) {
		this.root = other.root;
		this.cookies.putAll(other.cookies);
	}

	public HttpResponse<String> get(String path) {
		return send("GET", path, null);
	}

	public HttpResponse<String> head(String path) {
		return send("HEAD", path, null);
	}

	/** @param headers names and values, one after the other */
	public HttpResponse<String> post(String path, String json, String... headers) {
		return send("POST", path, json, headers);
	}

	public HttpResponse<String> login(String email, String password) {
		if (cookie("XSRF-TOKEN") == null) {
			get("/api/auth/me");
		}
		return post("/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
	}

	/** The current value, or null when the browser has no such cookie. */
	public String cookie(String name) {
		return cookies.get(name);
	}

	public void setCookie(String name, String value) {
		cookies.put(name, value);
	}

	/** The raw Set-Cookie header, to check its attributes. */
	public static String setCookieHeader(HttpResponse<?> response, String name) {
		return response.headers()
			.allValues("Set-Cookie")
			.stream()
			.filter(header -> header.startsWith(name + "="))
			.findFirst()
			.orElseThrow(() -> new AssertionError("The response sets no " + name + " cookie"));
	}

	private HttpResponse<String> send(String method, String path, String json, String... headers) {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(root + path))
			.timeout(Duration.ofSeconds(40))
			.method(method, json == null ? BodyPublishers.noBody() : BodyPublishers.ofString(json));
		if (json != null) {
			request.header("Content-Type", "application/json");
		}
		if (method.equals("POST") && cookie("XSRF-TOKEN") != null) {
			request.header("X-XSRF-TOKEN", cookie("XSRF-TOKEN"));
		}
		if (headers.length > 0) {
			request.headers(headers);
		}
		if (!cookies.isEmpty()) {
			request.header("Cookie", cookies.entrySet()
				.stream()
				.map(cookie -> cookie.getKey() + "=" + cookie.getValue())
				.collect(Collectors.joining("; ")));
		}
		try {
			HttpResponse<String> response = http.send(request.build(), BodyHandlers.ofString());
			response.headers().allValues("Set-Cookie").forEach(this::store);
			return response;
		}
		catch (IOException e) {
			throw new AssertionError("No answer from " + path, e);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new AssertionError(e);
		}
	}

	private void store(String header) {
		List<HttpCookie> parsed = HttpCookie.parse(header);
		for (HttpCookie cookie : parsed) {
			if (cookie.hasExpired()) {
				cookies.remove(cookie.getName());
			}
			else {
				cookies.put(cookie.getName(), cookie.getValue());
			}
		}
	}

}
