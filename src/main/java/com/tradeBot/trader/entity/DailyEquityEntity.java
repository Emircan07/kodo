package com.tradeBot.trader.entity;

import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Account value at the day's first check: what the daily loss limit is measured against. */
@Entity
@Table(name = "daily_equity")
@IdClass(DailyEquityEntity.Key.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class DailyEquityEntity {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Id
    @Column(name = "market", length = 20)
    private String market;

    @Id
    @Column(name = "trading_day")
    private LocalDate tradingDay;

    @Column(name = "equity", nullable = false, precision = 28, scale = 12)
    private BigDecimal equity;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Key implements Serializable {
        private Long userId;
        private String market;
        private LocalDate tradingDay;
    }
}
