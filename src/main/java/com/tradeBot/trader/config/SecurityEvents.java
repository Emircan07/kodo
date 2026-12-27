package com.tradeBot.trader.config;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Single place for security-relevant events (failed logins, throttling, rejected tokens and
 * signatures, account deletion). They go to the dedicated "security" logger so they can be routed
 * to a separate file or alerting pipeline. Values are sanitised so user input cannot forge log lines.
 */
public final class SecurityEvents {

    private static final Logger log = LoggerFactory.getLogger("security");

    private SecurityEvents() {
    }

    /** Same as {@link #warn(String, HttpServletRequest, String)} for the request bound to this thread. */
    public static void warn(String event, String detail) {
        warn(event, currentRequest(), detail);
    }

    public static void info(String event, String detail) {
        info(event, currentRequest(), detail);
    }

    private static HttpServletRequest currentRequest() {
        return org.springframework.web.context.request.RequestContextHolder.getRequestAttributes()
                instanceof org.springframework.web.context.request.ServletRequestAttributes attributes
                ? attributes.getRequest() : null;
    }

    public static void warn(String event, HttpServletRequest request, String detail) {
        log.warn("event={} ip={} detail={}", event, clientIp(request), clean(detail));
    }

    public static void info(String event, HttpServletRequest request, String detail) {
        log.info("event={} ip={} detail={}", event, clientIp(request), clean(detail));
    }

    static String clientIp(HttpServletRequest request) {
        return request == null ? "-" : clean(request.getRemoteAddr());
    }

    /** Drops control characters (CR/LF etc.) and caps length to keep one event per line. */
    static String clean(String value) {
        if (value == null) return "-";
        String cleaned = value.replaceAll("\\p{Cntrl}", "_");
        return cleaned.length() > 120 ? cleaned.substring(0, 120) + "…" : cleaned;
    }
}
