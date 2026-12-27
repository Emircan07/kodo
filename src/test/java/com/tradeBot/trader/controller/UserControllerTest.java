package com.tradeBot.trader.controller;

import com.tradeBot.trader.config.BinanceClientFactory;
import com.tradeBot.trader.entity.PositionEntity;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.BotConfigurationRepository;
import com.tradeBot.trader.repository.PositionRepository;
import com.tradeBot.trader.repository.UserRepository;
import com.tradeBot.trader.service.AccountService;
import org.junit.jupiter.api.BeforeEach;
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

class UserControllerTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final BotConfigurationRepository botConfigurationRepository = mock(BotConfigurationRepository.class);
    private final PositionRepository positionRepository = mock(PositionRepository.class);
    private final BinanceClientFactory clientFactory = mock(BinanceClientFactory.class);
    private final AccountService accountService = mock(AccountService.class);
    private final UserController controller = new UserController(userRepository, botConfigurationRepository,
            positionRepository, clientFactory, accountService);
    private final UserDetails principal = User.withUsername("alice").password("unused").authorities("ROLE_USER").build();
    private UserEntity user;

    @BeforeEach
    void setUp() {
        user = UserEntity.builder().id(3L).username("alice").build();
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user));
        when(userRepository.save(any(UserEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void trimsAndStoresKeysThenInvalidatesOnlyThatUsersClient() {
        var request = new UserController.ApiKeysRequest();
        request.setApiKey(" key ");
        request.setApiSecret(" secret ");

        var response = controller.updateApiKeys(principal, request);

        assertEquals("key", user.getBinanceApiKey());
        assertEquals("secret", user.getBinanceApiSecret());
        assertFalse(response.getBody().contains("key"));
        assertFalse(response.getBody().contains("secret"));
        verify(userRepository).save(user);
        verify(clientFactory).clearCacheForUser(3L);
    }

    @Test
    void openStockPositionDoesNotBlockBinanceKeyChange() {
        PositionEntity stock = PositionEntity.builder().market("US_STOCKS").status("OPEN").quantity(BigDecimal.ONE).build();
        when(positionRepository.findByUserId(3L)).thenReturn(List.of(stock));
        when(positionRepository.findByUserIdAndMarket(3L, "US_STOCKS")).thenReturn(List.of(stock));
        var request = new UserController.ApiKeysRequest();
        request.setApiKey("key");
        request.setApiSecret("secret");

        controller.updateApiKeys(principal, request);

        assertEquals("key", user.getBinanceApiKey());
    }

    @Test
    void openBinancePositionBlocksBinanceKeyChange() {
        when(positionRepository.findByUserIdAndMarket(3L, "BINANCE_SPOT")).thenReturn(List.of(
                PositionEntity.builder().status("OPEN").quantity(BigDecimal.ONE).build()));
        var request = new UserController.ApiKeysRequest();
        request.setApiKey("key");
        request.setApiSecret("secret");

        assertThrows(ResponseStatusException.class, () -> controller.updateApiKeys(principal, request));
        assertNull(user.getBinanceApiKey());
    }

    @Test
    void rejectsMissingPrincipalAndBlankCredentials() {
        var request = new UserController.ApiKeysRequest();
        request.setApiKey(" ");
        request.setApiSecret("secret");

        ResponseStatusException noPrincipal = assertThrows(ResponseStatusException.class,
                () -> controller.updateApiKeys(null, request));
        ResponseStatusException blankKey = assertThrows(ResponseStatusException.class,
                () -> controller.updateApiKeys(principal, request));

        assertEquals(HttpStatus.UNAUTHORIZED, noPrincipal.getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, blankKey.getStatusCode());
        verify(userRepository, never()).save(any());
        verifyNoInteractions(clientFactory);
    }

    @Test
    void reportsDeletedAccountWithoutEchoingSubmittedCredentials() {
        when(userRepository.findByUsername("alice")).thenReturn(Optional.empty());
        var request = new UserController.ApiKeysRequest();
        request.setApiKey("sensitive-key");
        request.setApiSecret("sensitive-secret");

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> controller.updateApiKeys(principal, request));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        assertFalse(exception.getReason().contains("sensitive"));
        verify(userRepository, never()).save(any());
    }
}
