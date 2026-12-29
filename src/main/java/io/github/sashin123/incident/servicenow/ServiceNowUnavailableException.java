package io.github.sashin123.incident.servicenow;

public class ServiceNowUnavailableException extends RuntimeException{
    public ServiceNowUnavailableException(String message, Throwable cause){
        super(message, cause);
    }
}
