package com.stockempresas.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.stockempresas.AbstractApiTest.MovableClock;
import com.stockempresas.shared.RateLimitCounter.Refusal;
import com.stockempresas.shared.RateLimitProperties.Limit;

class RateLimitTest {

	@Nested
	class Counter {

		private final Limit twoPerMinute = new Limit(2, Duration.ofMinutes(1));

		private final MovableClock time = new MovableClock();

		private final RateLimitCounter counter = new RateLimitCounter(time);

		@Test
		void refusesUntilTheWindowEndsWithoutStretchingIt() {
			assertThat(counter.take("ana", twoPerMinute)).isEmpty();
			time.advance(Duration.ofSeconds(20));
			assertThat(counter.take("ana", twoPerMinute)).isEmpty();

			assertThat(counter.take("ana", twoPerMinute)).contains(new Refusal(Duration.ofSeconds(40), true));
			time.advance(Duration.ofSeconds(39));
			assertThat(counter.take("ana", twoPerMinute)).contains(new Refusal(Duration.ofSeconds(1), false));
			assertThat(counter.take("leo", twoPerMinute)).isEmpty();
			time.advance(Duration.ofSeconds(1));

			assertThat(counter.take("ana", twoPerMinute)).isEmpty();
		}

		// The counter asks for the time once it is inside: the two would meet there if the second one could come in.
		@Test
		void checksAndCountsInOneStep() {
			var bothReady = new CyclicBarrier(2);
			var bothInside = new CyclicBarrier(2);
			var met = new AtomicBoolean();
			var counting = new RateLimitCounter(new MovableClock() {
				@Override
				public Instant instant() {
					try {
						bothInside.await(2, TimeUnit.SECONDS);
						met.set(true);
					}
					catch (TimeoutException | BrokenBarrierException | InterruptedException ex) {
						// Nobody else could come in.
					}
					return super.instant();
				}
			});
			var onlyOne = new Limit(1, Duration.ofMinutes(1));
			Supplier<Boolean> passes = () -> {
				try {
					bothReady.await(20, TimeUnit.SECONDS);
					return counting.take("ana", onlyOne).isEmpty();
				}
				catch (TimeoutException | BrokenBarrierException | InterruptedException ex) {
					throw new IllegalStateException(ex);
				}
			};

			var passed = Stream.of(passes, passes).map(CompletableFuture::supplyAsync).toList().stream()
				.map(CompletableFuture::join).toList();

			assertThat(met).as("both were inside at once").isFalse();
			assertThat(passed).containsExactlyInAnyOrder(true, false);
		}

		// Going through every address on each request would make everybody wait for the lock.
		@Test
		void forgetsTheExpiredWindowsOnlyOnceAMinute() {
			var short1 = new Limit(1, Duration.ofSeconds(10));
			counter.take("ana", short1);
			time.advance(Duration.ofSeconds(30));
			counter.take("leo", short1);

			assertThat(counter).extracting("windows", MAP).as("the last cleaning was 30 seconds ago")
				.containsOnlyKeys("ana", "leo");
			time.advance(Duration.ofSeconds(30));
			counter.take("eva", short1);

			assertThat(counter).extracting("windows", MAP).containsOnlyKeys("eva");
		}

		@Test
		void staysFastWithAHundredThousandAddresses() {
			for (int i = 0; i < 100_000; i++) {
				counter.take("address " + i, twoPerMinute);
			}

			long start = System.nanoTime();
			for (int i = 0; i < 10_000; i++) {
				counter.take("address " + i, twoPerMinute);
			}

			// Going through the whole map on each of them would take far longer than this.
			assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(1));
			time.advance(Duration.ofMinutes(1));
			counter.take("ana", twoPerMinute);
			assertThat(counter).extracting("windows", MAP).containsOnlyKeys("ana");
		}

	}

}
