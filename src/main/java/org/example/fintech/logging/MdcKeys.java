package org.example.fintech.logging;

/** MDC keys that appear in every log line (see logback-spring.xml). */
public final class MdcKeys {

    public static final String REQUEST_ID = "requestId";
    public static final String USER = "user";
    public static final String HTTP_METHOD = "method";
    public static final String PATH = "path";

    public static final String REQUEST_ID_HEADER = "X-Request-Id";

    private MdcKeys() {
    }
}
