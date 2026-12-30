package io.github.sashin123.incident.problem;

import java.time.Duration;
import java.time.Instant;

public class ProblemService {
    private final int recurrenceThreshold;
    private final Duration recurrenceWindow;

    public ProblemService(int recurrenceThreshold, Duration recurrenceWindow){
        this.recurrenceThreshold = recurrenceThreshold;
        this.recurrenceWindow = recurrenceWindow;
    }

    public Instant windowStart(Instant now){
        return now.minus(recurrenceWindow);
    }

    public boolean shouldOpenProblem(int recentIncidentCount){
        return recentIncidentCount >= recurrenceThreshold;
    }
}
