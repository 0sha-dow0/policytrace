package com.policytrace.demo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Loads the demo data at the first start, once the app already answers. Tests switch it off. */
@Component
@ConditionalOnBooleanProperty("app.demo.enabled")
@ConditionalOnBooleanProperty(name = "app.demo.load-at-start", matchIfMissing = true)
class DemoStart {

	private static final Logger log = LoggerFactory.getLogger(DemoStart.class);

	private final DemoData data;

	DemoStart(DemoData data) {
		this.data = data;
	}

	@EventListener(ApplicationReadyEvent.class)
	void loadInTheBackground() {
		Thread.ofPlatform().name("demo-data").daemon().start(() -> {
			try {
				data.loadIfEmpty();
			}
			catch (RuntimeException e) {
				log.warn("The demo data was not loaded. The broker can load it with Reset demo data. Reason: {}",
						e.getMessage());
			}
		});
	}

}
