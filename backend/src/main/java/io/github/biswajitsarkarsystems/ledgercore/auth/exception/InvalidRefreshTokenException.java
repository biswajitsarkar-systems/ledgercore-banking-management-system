package io.github.biswajitsarkarsystems.ledgercore.auth.exception;

public class InvalidRefreshTokenException extends RuntimeException {

    private final boolean reuseDetected;

    public InvalidRefreshTokenException(String message, boolean reuseDetected) {
        super(message);
        this.reuseDetected = reuseDetected;
    }

    public boolean isReuseDetected() {
        return reuseDetected;
    }
}