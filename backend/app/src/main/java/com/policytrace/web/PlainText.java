package com.policytrace.web;

/** Patterns for text that people type. Without them, a character the database cannot store would be a 500. */
public final class PlainText {

	/** No control characters and no half emoji. */
	public static final String LINE = "[^\\p{Cntrl}\\p{Cs}]*";

	/** The same, but line breaks and tabs are fine. */
	public static final String LINES = "[\\P{Cntrl}\\s&&\\P{Cs}]*";

	public static final String MESSAGE = "This contains a character we cannot save.";

	private PlainText() {
	}

}
