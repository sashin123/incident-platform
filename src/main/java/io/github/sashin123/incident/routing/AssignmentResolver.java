package io.github.sashin123.incident.routing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

public class AssignmentResolver {
    private final static Logger log = LoggerFactory.getLogger(AssignmentResolver.class);

    private final Map<String, String> byHostAndAlertType;

    private final Map<String, String> byAlertType;

    private final String defaultGroup;

    public AssignmentResolver(Map<String, String> byHostAndAlertType, Map<String, String> byAlertType, String defaultGroup){
        this.byHostAndAlertType = Map.copyOf(byHostAndAlertType);
        this.byAlertType = Map.copyOf(byAlertType);
        this.defaultGroup = defaultGroup;
    }

    public String resolve(String host, String alertType){
        String exact = byHostAndAlertType.get(host + ":" + alertType);
        if(exact != null){
            return exact;
        }

        String byType = byAlertType.get(alertType);
        if(byType != null){
            return byType;
        }
        log.warn("No assignment group configured for '{}:{}'; defaulting to '{}'", host, alertType, defaultGroup);
        return defaultGroup;
    }

}
