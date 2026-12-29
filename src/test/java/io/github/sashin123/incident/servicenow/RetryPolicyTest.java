package io.github.sashin123.incident.servicenow;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RetryPolicyTest {

    private static final int MAX_ATTEMPTS = 4;
    private static final Duration BASE_DELAY = Duration.ofSeconds(1);

    @Test
    void isRetryableStatusReturnsTrueFor429() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.isRetryableStatus(429);

        // then
        assertTrue(actual);
    }

    @Test
    void isRetryableStatusReturnsTrueFor500() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.isRetryableStatus(500);

        // then
        assertTrue(actual);
    }

    @Test
    void isRetryableStatusReturnsTrueFor503() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.isRetryableStatus(503);

        // then
        assertTrue(actual);
    }

    @Test
    void isRetryableStatusReturnsTrueFor599() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.isRetryableStatus(599);

        // then
        assertTrue(actual);
    }

    @Test
    void isRetryableStatusReturnsFalseFor400() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.isRetryableStatus(400);

        // then
        assertFalse(actual);
    }

    @Test
    void isRetryableStatusReturnsFalseFor401() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.isRetryableStatus(401);

        // then
        assertFalse(actual);
    }

    @Test
    void isRetryableStatusReturnsFalseFor403() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.isRetryableStatus(403);

        // then
        assertFalse(actual);
    }

    @Test
    void isRetryableStatusReturnsFalseFor404() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.isRetryableStatus(404);

        // then
        assertFalse(actual);
    }

    @Test
    void isRetryableStatusReturnsFalseFor499() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.isRetryableStatus(499);

        // then
        assertFalse(actual);
    }

    @Test
    void isRetryableStatusReturnsFalseFor600() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.isRetryableStatus(600);

        // then
        assertFalse(actual);
    }

    @Test
    void isRetryableStatusReturnsFalseFor200() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.isRetryableStatus(200);

        // then
        assertFalse(actual);
    }

    @Test
    void isRetryableStatusReturnsFalseFor201() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.isRetryableStatus(201);

        // then
        assertFalse(actual);
    }

    @Test
    void canRetryReturnsTrueForAttempt1() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.canRetry(1);

        // then
        assertTrue(actual);
    }

    @Test
    void canRetryReturnsTrueForAttempt2() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.canRetry(2);

        // then
        assertTrue(actual);
    }

    @Test
    void canRetryReturnsTrueForAttempt3() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.canRetry(3);

        // then
        assertTrue(actual);
    }

    @Test
    void canRetryReturnsFalseForAttempt4() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.canRetry(4);

        // then
        assertFalse(actual);
    }

    @Test
    void canRetryReturnsFalseForAttempt5() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        boolean actual = policy.canRetry(5);

        // then
        assertFalse(actual);
    }

    @Test
    void computeDelayReturnsPositiveRetryAfterDirectly() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.0);
        Duration retryAfter = Duration.ofSeconds(7);

        // when
        Duration actual = policy.computeDelay(1, retryAfter);

        // then
        assertEquals(Duration.ofSeconds(7), actual);
    }

    @Test
    void computeDelayFallsBackToBackoffWhenRetryAfterIsZero() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        Duration actual = policy.computeDelay(1, Duration.ZERO);

        // then
        assertEquals(Duration.ofSeconds(1), actual);
    }

    @Test
    void computeDelayFallsBackToBackoffWhenRetryAfterIsNegative() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        Duration actual = policy.computeDelay(1, Duration.ofSeconds(-2));

        // then
        assertEquals(Duration.ofSeconds(1), actual);
    }

    @Test
    void computeDelayReturnsBaseDelayForAttempt1AtMidpointJitter() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        Duration actual = policy.computeDelay(1, null);

        // then
        assertEquals(Duration.ofSeconds(1), actual);
    }

    @Test
    void computeDelayDoublesDelayForAttempt2AtMidpointJitter() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        Duration actual = policy.computeDelay(2, null);

        // then
        assertEquals(Duration.ofSeconds(2), actual);
    }

    @Test
    void computeDelayQuadruplesDelayForAttempt3AtMidpointJitter() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.5);

        // when
        Duration actual = policy.computeDelay(3, null);

        // then
        assertEquals(Duration.ofSeconds(4), actual);
    }

    @Test
    void computeDelayAppliesMinimumJitterWhenRandomIsZero() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 0.0);

        // when
        Duration actual = policy.computeDelay(1, null);

        // then
        assertEquals(Duration.ofMillis(800), actual);
    }

    @Test
    void computeDelayAppliesMaximumJitterWhenRandomIsOne() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, BASE_DELAY, () -> 1.0);

        // when
        Duration actual = policy.computeDelay(1, null);

        // then
        assertEquals(Duration.ofMillis(1200), actual);
    }

    @Test
    void computeDelayRoundsFractionalMillis() {
        // given
        RetryPolicy policy = new RetryPolicy(MAX_ATTEMPTS, Duration.ofMillis(101), () -> 0.123);

        // when
        Duration actual = policy.computeDelay(1, null);

        // then
        assertEquals(Duration.ofMillis(86), actual);
    }
}
