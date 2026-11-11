package com.wrt.excel.system.exception;

/**
 * 登录或小布对话触发限流时抛出，由 {@link GlobalExceptionHandler} 转为 HTTP 429。
 */
public class RateLimitExceededException extends RuntimeException {

    private final long retryAfterSeconds;

    public RateLimitExceededException(String message) {
        this(message, 0L);
    }

    public RateLimitExceededException(String message, long retryAfterSeconds) {
        super(message);
        this.retryAfterSeconds = Math.max(0L, retryAfterSeconds);
    }

    public int getStatus() {
        return 429;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
