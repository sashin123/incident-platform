package io.github.sashin123.incident.config;

import io.github.sashin123.incident.routing.Criticality;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

@ConfigurationProperties(prefix = "incident")
public class IncidentProperties {

    private Duration reopenWindow = Duration.ofHours(1);
    private Duration reparentWindow = Duration.ofMinutes(15);
    private int problemRecurrenceThreshold = 3;
    private Duration problemRecurrenceWindow = Duration.ofDays(7);
    private String defaultAssignmentGroup = "Service Desk";

    private Map<String, Criticality> hostCriticalities = new LinkedHashMap<>();
    private Map<String, String> dependencies = new LinkedHashMap<>();
    private Map<String, String> assignmentsByHostAndAlertType = new LinkedHashMap<>();
    private Map<String, String> assignmentsByAlertType = new LinkedHashMap<>();
    private Map<String, String> knowledgeArticles = new LinkedHashMap<>();

    private ServiceNow servicenow = new ServiceNow();
    private Worker worker = new Worker();

    public Duration getReopenWindow() {
        return reopenWindow;
    }

    public void setReopenWindow(Duration reopenWindow) {
        this.reopenWindow = reopenWindow;
    }

    public Duration getReparentWindow() {
        return reparentWindow;
    }

    public void setReparentWindow(Duration reparentWindow) {
        this.reparentWindow = reparentWindow;
    }

    public int getProblemRecurrenceThreshold() {
        return problemRecurrenceThreshold;
    }

    public void setProblemRecurrenceThreshold(int problemRecurrenceThreshold) {
        this.problemRecurrenceThreshold = problemRecurrenceThreshold;
    }

    public Duration getProblemRecurrenceWindow() {
        return problemRecurrenceWindow;
    }

    public void setProblemRecurrenceWindow(Duration problemRecurrenceWindow) {
        this.problemRecurrenceWindow = problemRecurrenceWindow;
    }

    public String getDefaultAssignmentGroup() {
        return defaultAssignmentGroup;
    }

    public void setDefaultAssignmentGroup(String defaultAssignmentGroup) {
        this.defaultAssignmentGroup = defaultAssignmentGroup;
    }

    public Map<String, Criticality> getHostCriticalities() {
        return hostCriticalities;
    }

    public void setHostCriticalities(Map<String, Criticality> hostCriticalities) {
        this.hostCriticalities = hostCriticalities;
    }

    public Map<String, String> getDependencies() {
        return dependencies;
    }

    public void setDependencies(Map<String, String> dependencies) {
        this.dependencies = dependencies;
    }

    public Map<String, String> getAssignmentsByHostAndAlertType() {
        return assignmentsByHostAndAlertType;
    }

    public void setAssignmentsByHostAndAlertType(Map<String, String> assignmentsByHostAndAlertType) {
        this.assignmentsByHostAndAlertType = assignmentsByHostAndAlertType;
    }

    public Map<String, String> getAssignmentsByAlertType() {
        return assignmentsByAlertType;
    }

    public void setAssignmentsByAlertType(Map<String, String> assignmentsByAlertType) {
        this.assignmentsByAlertType = assignmentsByAlertType;
    }

    public Map<String, String> getKnowledgeArticles() {
        return knowledgeArticles;
    }

    public void setKnowledgeArticles(Map<String, String> knowledgeArticles) {
        this.knowledgeArticles = knowledgeArticles;
    }

    public ServiceNow getServicenow() {
        return servicenow;
    }

    public void setServicenow(ServiceNow servicenow) {
        this.servicenow = servicenow;
    }

    public Worker getWorker() {
        return worker;
    }

    public void setWorker(Worker worker) {
        this.worker = worker;
    }

    public static class ServiceNow {
        private String mode = "fake";
        private String baseUrl = "";
        private String username;
        private String password;
        private Duration connectTimeout = Duration.ofSeconds(5);
        private Duration readTimeout = Duration.ofSeconds(10);
        private int maxAttempts = 4;
        private Duration retryBaseDelay = Duration.ofSeconds(1);

        public String getMode() {
            return mode;
        }

        public void setMode(String mode) {
            this.mode = mode;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public Duration getConnectTimeout() {
            return connectTimeout;
        }

        public void setConnectTimeout(Duration connectTimeout) {
            this.connectTimeout = connectTimeout;
        }

        public Duration getReadTimeout() {
            return readTimeout;
        }

        public void setReadTimeout(Duration readTimeout) {
            this.readTimeout = readTimeout;
        }

        public int getMaxAttempts() {
            return maxAttempts;
        }

        public void setMaxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
        }

        public Duration getRetryBaseDelay() {
            return retryBaseDelay;
        }

        public void setRetryBaseDelay(Duration retryBaseDelay) {
            this.retryBaseDelay = retryBaseDelay;
        }
    }

    public static class Worker {
        private boolean enabled = false;
        private long fixedDelayMs = 5000;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public long getFixedDelayMs() {
            return fixedDelayMs;
        }

        public void setFixedDelayMs(long fixedDelayMs) {
            this.fixedDelayMs = fixedDelayMs;
        }
    }
}
