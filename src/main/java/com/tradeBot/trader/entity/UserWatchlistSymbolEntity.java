package com.tradeBot.trader.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

@Entity
@Table(name = "user_watchlist_symbols", uniqueConstraints =
        @UniqueConstraint(name = "uk_user_watchlist_market_symbol", columnNames = {"user_id", "market", "symbol"}))
@Getter
@Setter
@NoArgsConstructor
public class UserWatchlistSymbolEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 20)
    private String symbol;

    @Column(nullable = false, length = 20)
    private String market = "BINANCE_SPOT";

    @Column(name = "asset_class", nullable = false, length = 20)
    private String assetClass = "CRYPTO";

    @Column(name = "quote_currency", nullable = false, length = 10)
    private String quoteCurrency = "USDT";

    @Column(name = "display_name", length = 120)
    private String displayName;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
    }
}
