package com.policytrace.web;

import java.util.List;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The words at the top of the generated page at /api/docs. */
@Configuration(proxyBeanMethods = false)
class ApiDocs {

	@Bean
	OpenAPI openApi() {
		return new OpenAPI().info(new Info().title("PolicyTrace API")
			.description("""
					Everything except this page, the health check and the login needs a session cookie. A POST also needs the \
					XSRF-TOKEN cookie repeated in the X-XSRF-TOKEN header. A POST that takes an Idempotency-Key header does \
					its work once per key, so it is safe to repeat. Amounts are text with 2 decimals, in US dollars. An error \
					is { code, message, fields }.""")
			.version("1"))
			// Otherwise it names the internal address of the backend.
			.servers(List.of(new Server().url("/")));
	}

}
