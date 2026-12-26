package com.policytrace.web;

import java.io.IOException;

import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

/** Writes {@link ApiError} bodies from places outside Spring MVC, such as security filters. */
@Component
public class ApiErrorWriter {

	private final JsonMapper json;

	public ApiErrorWriter(JsonMapper json) {
		this.json = json;
	}

	public void write(HttpServletResponse response, int status, ApiError error) throws IOException {
		response.setStatus(status);
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding("UTF-8");
		json.writeValue(response.getOutputStream(), error);
	}

}
