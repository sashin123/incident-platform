package io.github.sashin123.incident.servicenow;

import java.time.Duration;
import java.util.function.DoubleSupplier;

public class RetryPolicy {

    private final int maxAttempts;
    private final Duration baseDelay;
    private final DoubleSupplier randomSource;

    public RetryPolicy(int maxAttempts, Duration baseDelay, DoubleSupplier randomSource){
        this.maxAttempts = maxAttempts;
        this.baseDelay = baseDelay;
        this.randomSource = randomSource;
    }

    public boolean isRetryableStatus(int statusCode){
        return statusCode == 429 || statusCode >= 500 && statusCode <= 599;
    }

    public boolean canRetry(int attempt){
        return attempt < maxAttempts;
    }

    public Duration computeDelay(int attempt, Duration retryAfter){
        if(retryAfter != null && !retryAfter.isNegative() && !retryAfter.isZero()){
            return retryAfter;
        }
        Duration exponential = baseDelay.multipliedBy(1L << (attempt - 1));
        double jitterFactor = 0.8 + (0.4 * randomSource.getAsDouble());
        long delayMillis = Math.round(exponential.toMillis() * jitterFactor);
        return Duration.ofMillis(delayMillis);
    }
}
