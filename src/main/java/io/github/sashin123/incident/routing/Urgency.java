package io.github.sashin123.incident.routing;

public enum Urgency {
    HIGH(1),
    MEDIUM(2),
    LOW(3);

    private final int code;

    Urgency(int code) {

        this.code = code;
    }

    public int code(){
        return code;
    }

    public boolean isHigherThan(Urgency other){
        return this.code < other.code;
    }
}
