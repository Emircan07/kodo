package com.tradeBot.trader.controller;

import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CurrentUserTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final UserDetails principal = User.withUsername("alice").password("unused").authorities("ROLE_USER").build();

    @Test
    void returnsTheUserBehindThePrincipal() {
        UserEntity user = UserEntity.builder().username("alice").build();
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user));

        assertSame(user, CurrentUser.require(userRepository, principal));
    }

    @Test
    void rejectsMissingPrincipalWithoutTouchingTheRepository() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> CurrentUser.require(userRepository, null));

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatusCode());
        verifyNoInteractions(userRepository);
    }

    @Test
    void reportsDeletedAccountAsNotFound() {
        when(userRepository.findByUsername("alice")).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> CurrentUser.require(userRepository, principal));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }
}
