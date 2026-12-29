package com.stockempresas.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class IdempotencyKeyTest {

	private static final String TEXT = "7c1f0b52-6d0e-4d0b-9a55-0c9f5b1c2f11";

	@Test
	void keepsTheKeyAndMakesAHashOf64Characters() {
		var key = IdempotencyKey.of(TEXT.toUpperCase(), "movement", 7L);

		assertThat(key.value()).isEqualTo(UUID.fromString(TEXT));
		// SHA-256 of "8:movement1:7": a stored hash must stay valid when the code changes.
		assertThat(key.hash()).isEqualTo("525dd05903a5c5461f0582b89ac5274ddb9636b97e71daba7e2bc6ea25672449");
	}

	// Joined without care, the first three would be the same text.
	@Test
	void givesDifferentHashesToDifferentContents() {
		var contents = Stream.<List<Object>>of(List.of("ab", "c"), List.of("a", "bc"), List.of("abc"), List.of("a", "b", "c"),
				List.of("a|b"), List.of("a", "b"), List.of("1:a"), List.of("a"), Arrays.asList("a", null), List.of("a", ""),
				List.of("a", "-"), List.of("a", "null"), Arrays.asList(null, "a"));

		assertThat(contents.map(content -> IdempotencyKey.of(TEXT, content.toArray()).hash())).doesNotHaveDuplicates();
	}

	@Test
	void acceptsOnlyTheContentOfTheFirstTime() {
		var key = IdempotencyKey.of(TEXT, "movement", 7L);

		assertThatCode(() -> key.requireSameContent(IdempotencyKey.of(TEXT, "movement", 7L).hash())).doesNotThrowAnyException();
		assertThatExceptionOfType(BusinessException.class)
			.isThrownBy(() -> key.requireSameContent(IdempotencyKey.of(TEXT, "movement", 8L).hash()))
			.returns(ErrorCode.KEY_REUSED, BusinessException::code);
	}

	// Java reads "1-1-1-1-1" as a UUID.
	@ParameterizedTest
	@ValueSource(strings = { "", " ", "abc", "1-1-1-1-1", TEXT + "0", "{" + TEXT + "}", TEXT + "," + TEXT })
	void refusesATextThatIsNotAUuid(String text) {
		assertThatExceptionOfType(InvalidFieldException.class).isThrownBy(() -> IdempotencyKey.of(text, "movement"))
			.returns("Idempotency-Key", InvalidFieldException::field);
	}

}
