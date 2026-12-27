package com.tradeBot.trader.controller;

import com.tradeBot.trader.config.BinanceProxy;
import jakarta.validation.ConstraintViolation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.UUID;

/**
 * Every API error reaches the browser as {"message": "..."} in plain Turkish, saying what was wrong
 * and, where it helps, what to do next. The page translates it with static/js/i18n.js. Internals (stack traces, class names) stay in the server log.
 */
@Slf4j
@RestControllerAdvice
public class ApiValidationExceptionHandler {

    private static final Map<String, String> FIELD_LABELS = Map.ofEntries(
            Map.entry("apiKey", "API anahtarı"), Map.entry("apiSecret", "API gizli anahtarı"),
            Map.entry("symbol", "Sembol"), Map.entry("side", "İşlem yönü"), Map.entry("mode", "Mod"),
            Map.entry("amount", "Tutar"), Map.entry("quantity", "Miktar"),
            Map.entry("rsiEntry", "RSI giriş değeri"), Map.entry("rsiOversold", "RSI aşırı satım değeri"),
            Map.entry("rsiOverbought", "RSI aşırı alım değeri"), Map.entry("confirmationCount", "Onay sayısı"));

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> invalidRequest(MethodArgumentNotValidException exception) {
        FieldError error = exception.getBindingResult().getFieldError();
        String message = error == null ? "Gönderilen bilgiler eksik ya da hatalı." : describe(error);
        return body(HttpStatus.BAD_REQUEST, message);
    }

    // Spring Boot strips the reason from the default error body, so the dashboard only ever saw
    // its generic fallback text. Reasons here are user-facing messages written in the services.
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> statusException(ResponseStatusException exception) {
        String message = exception.getReason() != null ? exception.getReason() : statusMessage(exception.getStatusCode());
        return body(exception.getStatusCode(), message);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> unreadable(HttpMessageNotReadableException exception) {
        return body(HttpStatus.BAD_REQUEST, "İstek okunamadı: alanlardan biri beklenmeyen biçimde gönderildi. Sayfayı yenileyip tekrar dene.");
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Map<String, String>> missingParameter(MissingServletRequestParameterException exception) {
        return body(HttpStatus.BAD_REQUEST, label(exception.getParameterName()) + " bilgisi eksik.");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> typeMismatch(MethodArgumentTypeMismatchException exception) {
        return body(HttpStatus.BAD_REQUEST, label(exception.getName()) + " değeri geçersiz: \"" + exception.getValue() + "\".");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Map<String, String>> methodNotAllowed(HttpRequestMethodNotSupportedException exception) {
        return body(HttpStatus.METHOD_NOT_ALLOWED, "Bu işlem bu adreste desteklenmiyor. Sayfayı yenileyip tekrar dene.");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Map<String, String>> mediaType(HttpMediaTypeNotSupportedException exception) {
        return body(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "İstek biçimi desteklenmiyor; bilgiler JSON olarak gönderilmeli.");
    }

    static final String UNREACHABLE = "Bağlı servise (örneğin Binance) ulaşılamıyor. İnternet bağlantını ve borsaya erişimini kontrol et.";

    /** Anything unexpected: a short reference the user can quote, the full trace in the log. */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> unexpected(Exception exception) throws Exception {
        // Security and missing static pages keep their own handling (401/403 and the 404 page).
        if (exception instanceof AccessDeniedException || exception instanceof AuthenticationException
                || exception instanceof NoResourceFoundException) throw exception;
        if (exception instanceof ErrorResponse errorResponse) {
            return body(errorResponse.getStatusCode(), statusMessage(errorResponse.getStatusCode()));
        }
        if (BinanceProxy.isNetworkFailure(exception)) {
            log.warn("External service unreachable: {}", BinanceProxy.rootMessage(exception));
            return body(HttpStatus.SERVICE_UNAVAILABLE, UNREACHABLE);
        }
        String reference = UUID.randomUUID().toString().substring(0, 8);
        log.error("Unhandled API error ref={}", reference, exception);
        return body(HttpStatus.INTERNAL_SERVER_ERROR,
                "Beklenmeyen bir hata oluştu. Tekrar dene; sorun sürerse destek ekibine şu kodu ilet: " + reference);
    }

    static String describe(FieldError error) {
        String field = error.getField();
        String label = label(field);
        String code = error.getCode() == null ? "" : error.getCode();
        Map<String, Object> attributes = constraintAttributes(error);
        return switch (code) {
            case "NotBlank", "NotNull", "NotEmpty" -> label + " boş bırakılamaz.";
            case "Size", "Length" -> sizeMessage(label, attributes);
            case "Email" -> "Geçerli bir e-posta adresi yaz (örnek: ad@alanadi.com).";
            case "AssertTrue" -> "acceptedTerms".equals(field)
                    ? "Devam etmek için 18 yaşından büyük olduğunu ve koşulları kabul ettiğini onaylamalısın."
                    : label + " onaylanmalı.";
            case "Pattern" -> label + " biçimi geçersiz.";
            case "Min", "DecimalMin" -> label + " en az " + attributes.getOrDefault("value", "") + " olmalı.";
            case "Max", "DecimalMax" -> label + " en fazla " + attributes.getOrDefault("value", "") + " olabilir.";
            case "Positive" -> label + " sıfırdan büyük olmalı.";
            case "PositiveOrZero" -> label + " negatif olamaz.";
            case "Digits" -> label + " çok fazla basamak içeriyor.";
            default -> label + " geçersiz.";
        };
    }

    private static String sizeMessage(String label, Map<String, Object> attributes) {
        int min = attributes.get("min") instanceof Number number ? number.intValue() : 0;
        int max = attributes.get("max") instanceof Number number ? number.intValue() : Integer.MAX_VALUE;
        if (min > 0 && max < Integer.MAX_VALUE) return label + " " + min + "–" + max + " karakter olmalı.";
        if (min > 0) return label + " en az " + min + " karakter olmalı.";
        return label + " en fazla " + max + " karakter olabilir.";
    }

    private static Map<String, Object> constraintAttributes(FieldError error) {
        try {
            ConstraintViolation<?> violation = error.unwrap(ConstraintViolation.class);
            return violation.getConstraintDescriptor().getAttributes();
        } catch (RuntimeException notAViolation) {
            return Map.of();
        }
    }

    private static String label(String field) {
        if (field == null) return "Alan";
        String leaf = field.contains(".") ? field.substring(field.lastIndexOf('.') + 1) : field;
        return FIELD_LABELS.getOrDefault(leaf, leaf);
    }

    private static String statusMessage(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> "Gönderilen bilgiler eksik ya da hatalı.";
            case 401 -> "Oturumun sona erdi. Tekrar giriş yap.";
            case 403 -> "Bu işlem için yetkin yok.";
            case 404 -> "İstenen kayıt bulunamadı.";
            case 409 -> "Bu işlem mevcut durumla çakışıyor. Sayfayı yenileyip tekrar dene.";
            case 429 -> "Çok fazla istek gönderildi. Biraz bekleyip tekrar dene.";
            case 502, 503, 504 -> "Bağlı servis şu anda yanıt vermiyor. Biraz sonra tekrar dene.";
            default -> "İstek tamamlanamadı (HTTP " + status.value() + ").";
        };
    }

    private static ResponseEntity<Map<String, String>> body(HttpStatusCode status, String message) {
        return ResponseEntity.status(status).body(Map.of("message", message));
    }
}
