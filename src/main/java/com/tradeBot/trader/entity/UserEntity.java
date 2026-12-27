
package com.tradeBot.trader.entity;

import com.tradeBot.trader.config.AesEncryptionConverter;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false)
    private String username;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;

    @Convert(converter = AesEncryptionConverter.class)
    @Column(name = "binance_api_key", length = 512)
    private String binanceApiKey;

    @Convert(converter = AesEncryptionConverter.class)
    @Column(name = "binance_api_secret", length = 512)
    private String binanceApiSecret;

    @Column(name = "binance_environment", nullable = false, length = 10)
    @Builder.Default
    private String binanceEnvironment = "TESTNET";

    @Convert(converter = AesEncryptionConverter.class)
    @Column(name = "alpaca_paper_api_key", length = 512)
    private String alpacaPaperApiKey;

    @Convert(converter = AesEncryptionConverter.class)
    @Column(name = "alpaca_paper_api_secret", length = 512)
    private String alpacaPaperApiSecret;
}
