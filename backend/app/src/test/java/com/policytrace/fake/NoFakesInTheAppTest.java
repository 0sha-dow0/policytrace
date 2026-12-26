package com.policytrace.fake;

import static com.policytrace.Story.error;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import org.springframework.boot.test.web.server.LocalServerPort;

import com.policytrace.IntegrationTest;
import com.policytrace.PolicyTraceApplication;
import com.policytrace.Story;

/** The fake pages mark a policy as paid with one click, so they must never reach the deployed app. */
@IntegrationTest
class NoFakesInTheAppTest {

	@LocalServerPort
	int port;

	/** app.jar is built from this folder only. */
	@Test
	void theFolderThatBecomesTheAppHasNoFakes() throws Exception {
		Path classes = Path.of(PolicyTraceApplication.class.getProtectionDomain().getCodeSource().getLocation().toURI());

		assertThat(classes).endsWith(Path.of("target", "classes"));
		try (Stream<Path> files = Files.walk(classes)) {
			assertThat(files.filter(Files::isRegularFile).toList()).isNotEmpty()
				.allSatisfy(file -> assertThat(Files.readString(file, StandardCharsets.ISO_8859_1))
					.doesNotContainIgnoringCase("api/fake"));
		}
	}

	@Test
	void withoutTheTestPagesTheirPathsDoNotExist() {
		Story story = new Story(port);

		error(story.customer.get("/api/fake/stripe/x"), 404, "NOT_FOUND");
		error(story.customer.post("/api/fake/stripe/x/pay", null), 404, "NOT_FOUND");
		error(story.customer.post("/api/fake/docusign/x/sign", null), 404, "NOT_FOUND");
	}

}
