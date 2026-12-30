package io.github.sashin123.incident.servicenow;

import io.github.sashin123.incident.routing.Urgency;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class RetryingServiceNowClient implements ServiceNowClient {

    private final ServiceNowClient delegate;
    private final RetryPolicy retryPolicy;
    private final Consumer<Duration> sleeper;


    public RetryingServiceNowClient(ServiceNowClient delegate, RetryPolicy retryPolicy, Consumer<Duration> sleeper) {
        this.delegate = delegate;
        this.retryPolicy = retryPolicy;
        this.sleeper = sleeper;
    }

    @Override
    public CreatedIncident createIncident(CreateIncidentRequest request) {
        AtomicBoolean mayAlreadyExist = new AtomicBoolean(false);
        return executeWithRetry(() ->{
            if(mayAlreadyExist.get()){
                Optional<CreatedIncident> existing = delegate.findByCorrelationId(request.correlationId());
                if(existing.isPresent()){
                    return existing.get();
                }
            }
            try {
                return delegate.createIncident(request);
            }catch (ResourceAccessException e){
                mayAlreadyExist.set(true);
                throw e;
            }catch(RestClientResponseException e){
                if(e.getStatusCode().value() >= 500){
                    mayAlreadyExist.set(true);
                }
                throw e;
            }
        });
    }

    @Override
    public Optional<IncidentStatus> getIncidentStatus(String sysId) {
        return executeWithRetry(() -> delegate.getIncidentStatus(sysId));
    }

    @Override
    public void raiseUrgency(String sysId, Urgency urgency) {
        executeWithRetry(() -> {
            delegate.raiseUrgency(sysId, urgency);
            return null;
        });
    }

    @Override
    public void reopen(String sysId, Urgency newUrgency) {
        executeWithRetry(() -> {
            delegate.reopen(sysId, newUrgency);
            return null;
        });
    }

    @Override
    public void setParent(String childSysId, String parentSysId) {
        executeWithRetry(() -> {
            delegate.setParent(childSysId, parentSysId);
            return null;
        });
    }

    @Override
    public Optional<CreatedIncident> findByCorrelationId(String correlationId) {
        return executeWithRetry(() -> delegate.findByCorrelationId(correlationId));
    }

    @Override
    public CreatedProblem createProblem(CreateProblemRequest request) {
        return executeWithRetry(() -> delegate.createProblem(request));
    }

    @Override
    public void linkIncidentToProblem(String incidentSysId, String problemSysId) {
        executeWithRetry(() -> {
            delegate.linkIncidentToProblem(incidentSysId, problemSysId);
            return null;

        });
    }

    @Override
    public Optional<String> findKbArticleSysId(String kbNumber) {
        return executeWithRetry(() -> delegate.findKbArticleSysId(kbNumber));
    }

    @Override
    public void attachKnowledge(String taskSysId, String kbSysId) {
        executeWithRetry(() -> {
            delegate.attachKnowledge(taskSysId, kbSysId);
            return null;
        });
    }

    @Override
    public void addProblemWorkNote(String problemSysId, String note) {
        executeWithRetry(() -> {
            delegate.addProblemWorkNote(problemSysId, note);
            return null;
        });

    }

    private static Duration parseRetry(HttpHeaders headers) {
        if (headers == null) {
            return null;
        }
        String raw = headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (raw == null || raw.isBlank()) return null;
        try {
            long seconds = Long.parseLong(raw.trim());
            return Duration.ofSeconds(seconds);
        } catch (NumberFormatException e) {
            return null;
        }

    }

    private <T> T executeWithRetry(Supplier<T> call) {
        int attempt = 1;
        while (true) {
            try {
                return call.get();
            } catch (RestClientResponseException e) {
                int status = e.getStatusCode().value();
                if (!retryPolicy.isRetryableStatus(status)) {
                    throw e;
                }
                if (!retryPolicy.canRetry(attempt)) {
                    throw new ServiceNowUnavailableException("Failed with " + status, e);
                }
                Duration retryAfter = parseRetry(e.getResponseHeaders());
                sleeper.accept(retryPolicy.computeDelay(attempt, retryAfter));
                attempt++;
            } catch (ResourceAccessException e) {
                if (!retryPolicy.canRetry(attempt)) {
                    throw new ServiceNowUnavailableException("Timed out", e);
                }
                sleeper.accept(retryPolicy.computeDelay(attempt, null));
                attempt++;
            }
        }
    }
}
