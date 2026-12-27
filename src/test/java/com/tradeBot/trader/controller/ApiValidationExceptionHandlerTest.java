package com.tradeBot.trader.controller;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ApiValidationExceptionHandlerTest {

    private final ApiValidationExceptionHandler handler = new ApiValidationExceptionHandler();

    @Test
    void exposesTheReasonOfAResponseStatusExceptionAsMessage() {
        var response = handler.statusException(
                new ResponseStatusException(HttpStatus.CONFLICT, "Önce profilden Alpaca Paper hesabını bağla."));

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals(Map.of("message", "Önce profilden Alpaca Paper hesabını bağla."), response.getBody());
    }

    @Test
    void fallsBackToAReadableMessageWhenNoReasonIsGiven() {
        var response = handler.statusException(new ResponseStatusException(HttpStatus.NOT_FOUND));

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals(Map.of("message", "İstenen kayıt bulunamadı."), response.getBody());
    }

    @Test
    void networkOutageIsNamedInsteadOfAnUnexpectedError() throws Exception {
        var response = handler.unexpected(new IllegalStateException("Binance mum verisi alınamadı.",
                new java.net.SocketException("Connection reset")));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertEquals(ApiValidationExceptionHandler.UNREACHABLE, response.getBody().get("message"));
    }
}
