package io.github.sashin123.incident.routing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

public class ConfigCriticalityLookup implements CriticalityLookup{
    private static final Logger log = LoggerFactory.getLogger(ConfigCriticalityLookup.class);

    private final Map<String, Criticality> hostCriticalities;

    public ConfigCriticalityLookup(Map<String, Criticality> hostCriticalities){
        this.hostCriticalities = Map.copyOf(hostCriticalities);
    }

    @Override
    public Criticality lookup(String host) {
        Criticality criticality = hostCriticalities.get(host);
        if(criticality !=null){
            return criticality;
        }
        log.warn("No criticality configured for host '{}'; defaulting to MEDIUM", host);
        return Criticality.MEDIUM;
    }
}
