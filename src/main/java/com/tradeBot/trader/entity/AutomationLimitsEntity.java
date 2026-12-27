package com.tradeBot.trader.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** A user's own ceilings for automatic buys. A null limit is off; no row means nothing was ever set. */
@Entity
@Table(name = "automation_limits")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AutomationLimitsEntity {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "daily_loss_percent", precision = 5, scale = 2)
    private BigDecimal dailyLossPercent;

    @Column(name = "daily_max_entries")
    private Integer dailyMaxEntries;

    @Column(name = "max_position_percent", precision = 5, scale = 2)
    private BigDecimal maxPositionPercent;

    @Column(name = "entries_paused", nullable = false)
    private boolean entriesPaused;

    @Column(name = "paused_at")
    private OffsetDateTime pausedAt;

    @Column(name = "paused_by", length = 10)
    private String pausedBy;
}
