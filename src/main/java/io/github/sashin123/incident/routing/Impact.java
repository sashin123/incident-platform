package io.github.sashin123.incident.routing;

public enum Impact {
    HIGH(1),
    MEDIUM(2),
    LOW(3);

    private final int code;

    Impact(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }
}
