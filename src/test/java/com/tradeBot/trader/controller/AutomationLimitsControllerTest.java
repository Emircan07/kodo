package com.tradeBot.trader.controller;

import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.UserRepository;
import com.tradeBot.trader.service.EntryLimitService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AutomationLimitsControllerTest {

    private final UserRepository users = mock(UserRepository.class);
    private final EntryLimitService service = mock(EntryLimitService.class);
    private final AutomationLimitsController controller = new AutomationLimitsController(users, service);
    private final UserDetails principal = User.withUsername("alice").password("unused").authorities("ROLE_USER").build();
    private final UserEntity alice = UserEntity.builder().id(5L).username("alice").build();

    @Test
    void requestsWithoutASessionAreRejected() {
        var request = new EntryLimitService.LimitsRequest(null, null, null);
        for (org.junit.jupiter.api.function.Executable call : List.<org.junit.jupiter.api.function.Executable>of(
                () -> controller.get(null), () -> controller.update(null, request),
                () -> controller.pause(null), () -> controller.resume(null))) {
            assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class, call).getStatusCode());
        }
        verifyNoInteractions(service);
    }

    @Test
    void actsOnTheSignedInUserAndReturnsWhatWasStored() {
        when(users.findByUsername("alice")).thenReturn(Optional.of(alice));
        var request = new EntryLimitService.LimitsRequest(new BigDecimal("2"), 6, new BigDecimal("20"));
        var stored = new EntryLimitService.LimitsView(new BigDecimal("2.00"), 6, new BigDecimal("20.00"), false, null, List.of());
        when(service.update(alice, request)).thenReturn(stored);

        assertSame(stored, controller.update(principal, request));
        controller.pause(principal);
        controller.resume(principal);

        verify(service).pause(alice, "USER");
        verify(service).resume(alice);
    }
}
