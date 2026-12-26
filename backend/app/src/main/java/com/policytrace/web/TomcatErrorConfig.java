package com.policytrace.web;

import java.io.IOException;

import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ErrorReportValve;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;

/** Tomcat refuses some broken requests before Spring sees them. This replaces its HTML page with our error body. */
@Configuration
class TomcatErrorConfig {

	@Bean
	WebServerFactoryCustomizer<TomcatServletWebServerFactory> jsonTomcatErrors(JsonMapper json) {
		return factory -> factory.addContextCustomizers(
				context -> context.getParent().getPipeline().addValve(new JsonErrorReportValve(json)));
	}

	private static final class JsonErrorReportValve extends ErrorReportValve {

		private static final Logger log = LoggerFactory.getLogger(JsonErrorReportValve.class);

		private final JsonMapper json;

		JsonErrorReportValve(JsonMapper json) {
			this.json = json;
		}

		@Override
		protected void report(Request request, Response response, Throwable error) {
			HttpStatusCode status = HttpStatusCode.valueOf(response.getStatus());
			if (!status.isError() || response.getContentWritten() > 0 || !response.setErrorReported()) {
				return;
			}
			try {
				response.setContentType(MediaType.APPLICATION_JSON_VALUE);
				response.setCharacterEncoding("UTF-8");
				response.getReporter().write(json.writeValueAsString(ApiError.forStatus(status)));
				response.finishResponse();
			}
			catch (IOException e) {
				log.debug("The caller left before the error was sent", e);
			}
		}

	}

}
