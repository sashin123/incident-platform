package io.github.sashin123.incident.grouping;

import java.time.Duration;
import java.time.Instant;

public class GroupingService {

    private final Duration reparentWindow;

    public GroupingService(Duration reparentWindow){
        this.reparentWindow = reparentWindow;
    }

    public boolean shouldReparent(Instant childCreatedAt, Instant now, Long existingParentId){
        if(existingParentId != null){
            return false;
        }
        if(childCreatedAt == null){
            return false;
        }
        return Duration.between(childCreatedAt, now).compareTo(reparentWindow) < 0;
    }
}
