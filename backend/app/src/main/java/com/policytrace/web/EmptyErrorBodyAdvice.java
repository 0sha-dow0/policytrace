package com.policytrace.web;

import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/** Adds the standard body to errors returned without one, such as Actuator's 404 for an unknown metric. */
@RestControllerAdvice
class EmptyErrorBodyAdvice implements ResponseBodyAdvice<Object> {

	@Override
	public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
		return true;
	}

	@Override
	public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
			Class<? extends HttpMessageConverter<?>> converterType, ServerHttpRequest request,
			ServerHttpResponse response) {
		if (body != null || !(response instanceof ServletServerHttpResponse servletResponse)) {
			return body;
		}
		HttpStatusCode status = HttpStatusCode.valueOf(servletResponse.getServletResponse().getStatus());
		if (!status.isError()) {
			return null;
		}
		response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
		return ApiError.forStatus(status);
	}

}
