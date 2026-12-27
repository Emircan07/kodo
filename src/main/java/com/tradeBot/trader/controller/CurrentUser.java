package com.tradeBot.trader.controller;

import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.server.ResponseStatusException;

final class CurrentUser {

    private CurrentUser() { }

    static UserEntity require(UserRepository userRepository, UserDetails principal) {
        if (principal == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Oturum açmanız gerekiyor.");
        return userRepository.findByUsername(principal.getUsername())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Kullanıcı bulunamadı."));
    }
}
