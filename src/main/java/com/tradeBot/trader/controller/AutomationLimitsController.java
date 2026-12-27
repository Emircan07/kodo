package com.tradeBot.trader.controller;

import com.tradeBot.trader.repository.UserRepository;
import com.tradeBot.trader.service.EntryLimitService;
import com.tradeBot.trader.service.EntryLimitService.LimitsRequest;
import com.tradeBot.trader.service.EntryLimitService.LimitsView;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/bot/limits")
@RequiredArgsConstructor
public class AutomationLimitsController {

    private final UserRepository userRepository;
    private final EntryLimitService entryLimitService;

    @GetMapping
    public LimitsView get(@AuthenticationPrincipal UserDetails userDetails) {
        return entryLimitService.view(CurrentUser.require(userRepository, userDetails));
    }

    @PutMapping
    public LimitsView update(@AuthenticationPrincipal UserDetails userDetails, @RequestBody LimitsRequest request) {
        return entryLimitService.update(CurrentUser.require(userRepository, userDetails), request);
    }

    @PostMapping("/pause")
    public LimitsView pause(@AuthenticationPrincipal UserDetails userDetails) {
        return entryLimitService.pause(CurrentUser.require(userRepository, userDetails), "USER");
    }

    @PostMapping("/resume")
    public LimitsView resume(@AuthenticationPrincipal UserDetails userDetails) {
        return entryLimitService.resume(CurrentUser.require(userRepository, userDetails));
    }
}
