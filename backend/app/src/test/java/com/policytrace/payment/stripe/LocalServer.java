package com.policytrace.payment.stripe;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** Plays Stripe or DocuSign on this machine: gives the answers a test wants, and remembers every request. */
public final class LocalServer implements AutoCloseable {

	private final HttpServer server;

	private final ExecutorService threads = Executors.newCachedThreadPool();

	private final List<Request> requests = new CopyOnWriteArrayList<>();

	private volatile Function<Request, Answer> answers = request -> new Answer(404, "{}");

	public LocalServer() {
		try {
			server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		server.setExecutor(threads);
		server.createContext("/", this::handle);
		server.start();
	}

	public String address() {
		return "http://127.0.0.1:" + server.getAddress().getPort();
	}

	public void answer(int status, String body) {
		answers = request -> new Answer(status, body);
	}

	public void answer(Function<Request, Answer> newAnswers) {
		answers = newAnswers;
	}

	/** Takes every request, but never answers. */
	public void hang() {
		answers = request -> {
			try {
				Thread.sleep(60_000);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return new Answer(500, "{}");
		};
	}

	public List<Request> requests() {
		return requests;
	}

	public Request only() {
		if (requests.size() != 1) {
			throw new AssertionError("Expected one request, but got " + requests);
		}
		return requests.getFirst();
	}

	private void handle(HttpExchange exchange) throws IOException {
		try (exchange) {
			Request request = new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
					exchange.getRequestURI().getRawQuery(), exchange.getRequestHeaders(),
					new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			requests.add(request);
			Answer answer = answers.apply(request);
			byte[] body = answer.body().getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().set("Content-Type", "application/json");
			exchange.sendResponseHeaders(answer.status(), body.length == 0 ? -1 : body.length);
			exchange.getResponseBody().write(body);
		}
	}

	@Override
	public void close() {
		server.stop(0);
		threads.shutdownNow();
	}

	public record Answer(int status, String body) {
	}

	public record Request(String method, String path, String query, Headers headers, String body) {

		public String header(String name) {
			return headers.getFirst(name);
		}

		/** The fields of a form, or of the query for a GET. */
		public Map<String, String> fields() {
			Map<String, String> fields = new LinkedHashMap<>();
			for (String field : (body.isEmpty() ? query : body).split("&")) {
				String[] parts = field.split("=", 2);
				fields.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
						URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
			}
			return fields;
		}

	}

}
