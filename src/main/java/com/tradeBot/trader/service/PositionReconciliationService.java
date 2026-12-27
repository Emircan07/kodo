package com.tradeBot.trader.service;

import com.tradeBot.trader.entity.CommissionEntity;
import com.tradeBot.trader.entity.OrderEntity;
import com.tradeBot.trader.entity.PositionEntity;
import com.tradeBot.trader.entity.UserEntity;
import com.tradeBot.trader.repository.CommissionRepository;
import com.tradeBot.trader.repository.OrderRepository;
import com.tradeBot.trader.repository.PositionRepository;
import com.tradeBot.trader.repository.TradeRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.ArrayList;

@Service
@RequiredArgsConstructor
@Slf4j
public class PositionReconciliationService {

    private static final String BUY = "BUY";
    private static final String SELL = "SELL";
    private static final String OPEN = "OPEN";
    private static final String PARTIALLY_CLOSED = "PARTIALLY_CLOSED";
    private static final String CLOSED = "CLOSED";
    private static final String BTC = "BTC";
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final Set<String> ENDED_EARLY = Set.of("CANCELED", "EXPIRED", "EXPIRED_IN_MATCH");

    private final OrderRepository orderRepository;
    private final PositionRepository positionRepository;
    private final CommissionRepository commissionRepository;
    private final TradeRepository tradeRepository;
    private final CommissionValuationService commissionValuationService;

    @Transactional
    public int reconcileUserPositions(UserEntity user) {
        if (user == null || user.getId() == null) {
            throw new IllegalArgumentException("User cannot be null.");
        }

        commissionValuationService.valuePendingCommissions(user.getId());

        List<OrderEntity> potentialOrders = orderRepository.findUnprocessedBotOrders(user.getId());

        int processedCount = 0;

        for (OrderEntity order : potentialOrders) {
            if (!isOrderUnprocessed(order)) {
                continue;
            }

            OrderEntity lockedOrder = orderRepository.findByIdForUpdate(order.getId()).orElse(null);
            if (lockedOrder == null || lockedOrder.getUser() == null ||
                    !lockedOrder.getUser().getId().equals(user.getId())) {
                continue;
            }

            try {
                if (processOrder(lockedOrder)) {
                    processedCount++;
                }
            } catch (IllegalStateException exception) {
                // An ended order never changes again: one that no longer fits the ledger must not block the rest.
                if (!ENDED_EARLY.contains(lockedOrder.getStatus())) throw exception;
                log.error("Could not apply the fills of ended order {} to a position.", lockedOrder.getId(), exception);
            }
        }
        return processedCount;
    }

    private boolean isOrderUnprocessed(OrderEntity order) {
        if (zeroIfNull(order.getQuantity()).compareTo(zeroIfNull(order.getProcessedExecutedQuantity())) < 0
                || zeroIfNull(order.getCumulativeQuoteQty()).compareTo(zeroIfNull(order.getProcessedQuoteQuantity())) < 0) {
            return true;
        }
        // 1. Check if quantity is not yet fully processed
        if (zeroIfNull(order.getQuantity()).compareTo(zeroIfNull(order.getProcessedExecutedQuantity())) > 0) {
            log.info("Order {} unprocessed: quantity not fully processed", order.getId());
            return true;
        }

        // 2. Check if commissions are not yet fully processed
        List<CommissionEntity> commissions = commissionRepository.findByOrder_Id(order.getId());
        for (CommissionEntity c : commissions) {
            if (c.getAccountingAppliedAt() == null) {
                log.debug("Order {} unprocessed: commission {} not applied", order.getId(), c.getId());
                return true;
            }
        }

        // 3. Check for simple commission amount on the order itself
        if (zeroIfNull(order.getCommissionAmount()).compareTo(zeroIfNull(order.getProcessedCommissionAmount())) > 0) {
            log.debug("Order {} unprocessed: simple commission not processed", order.getId());
            return true;
        }

        return false;
    }

    private boolean processOrder(OrderEntity order) {
        BigDecimal executedQuantity = zeroIfNull(order.getQuantity());
        BigDecimal processedQuantity = zeroIfNull(order.getProcessedExecutedQuantity());
        BigDecimal quantityDelta = executedQuantity.subtract(processedQuantity);

        BigDecimal cumulativeQuote = zeroIfNull(order.getCumulativeQuoteQty());
        BigDecimal processedQuote = zeroIfNull(order.getProcessedQuoteQuantity());
        BigDecimal quoteDelta = cumulativeQuote.subtract(processedQuote);

        if (quantityDelta.compareTo(ZERO) < 0 || quoteDelta.compareTo(ZERO) < 0) {
            throw new IllegalStateException("Quantity or Quote decreased unexpectedly. Order ID: " + order.getId());
        }

        CommissionDelta commissionDelta = calculateCommissionDelta(order);

        if (quantityDelta.compareTo(ZERO) == 0 && quoteDelta.compareTo(ZERO) == 0
                && commissionDelta.btcAmount().compareTo(ZERO) == 0
                && commissionDelta.usdtAmount().compareTo(ZERO) == 0
                && commissionDelta.appliedCommissionRecords().isEmpty()) {
            if (commissionDelta.hasPendingThirdAssetCommission()) {
                PositionEntity position = resolvePositionForCommission(order);
                position.setCommissionAccountingComplete(false);
                positionRepository.save(position);
                order.setPosition(position);
            }
            return false;
        }

        String side = order.getSide();
        if (BUY.equalsIgnoreCase(side)) {
            processBuyOrder(order, quantityDelta, quoteDelta, commissionDelta);
        } else if (SELL.equalsIgnoreCase(side)) {
            processSellOrder(order, quantityDelta, quoteDelta, commissionDelta);
        } else {
            throw new IllegalStateException("Unsupported order side: " + side);
        }

        order.setProcessedExecutedQuantity(executedQuantity);
        order.setProcessedQuoteQuantity(cumulativeQuote);
        order.setProcessedBtcCommissionAmount(commissionDelta.totalBtcCommission());
        order.setProcessedUsdtCommissionAmount(commissionDelta.totalUsdtCommission());

        if (commissionDelta.hasPendingThirdAssetCommission() &&
                commissionRepository.findByOrder_Id(order.getId()).isEmpty()) {
            order.setProcessedUnsupportedCommission(true);
        }

        if (!commissionDelta.appliedCommissionRecords().isEmpty()) {
            OffsetDateTime appliedAt = OffsetDateTime.now();
            for (CommissionEntity commission : commissionDelta.appliedCommissionRecords()) {
                commission.setAccountingAppliedAt(appliedAt);
                commission.setAccountingProcessed(true);
            }
            commissionRepository.saveAll(commissionDelta.appliedCommissionRecords());
        }

        orderRepository.save(order);

        if (order.getPosition() != null) {
            // Use the position already associated with the order to avoid redundant locking
            PositionEntity reconciledPosition = order.getPosition();
            reconciledPosition.setCommissionAccountingComplete(
                    verifyPositionAccountingComplete(reconciledPosition, order.getUser()));
            positionRepository.save(reconciledPosition);
        }

        if (order.getPosition() != null && order.getOrderId() != null && !order.getOrderId().isBlank()) {
            tradeRepository.linkTradesToPosition(order.getUser().getId(), order.getOrderId(),
                    order.getPosition().getId(), order.getSessionId());
        }

        return true;
    }

    private boolean verifyPositionAccountingComplete(PositionEntity position, UserEntity user) {
        // Audit all orders linked to this position
        List<OrderEntity> orders = orderRepository.findByUserAndSymbolOrderByCreatedAtAsc(
                user, position.getSymbol());

        for (OrderEntity order : orders) {
            if (order.getPosition() == null || !order.getPosition().getId().equals(position.getId())) {
                continue;
            }
            if ("PENDING".equals(order.getCommissionSyncStatus())) return false;
            List<CommissionEntity> commissions = commissionRepository.findByOrder_Id(order.getId());
            for (CommissionEntity c : commissions) {
                String asset = normalizeAsset(c.getAsset());
                boolean directlyValued = BTC.equals(asset) || "USDT".equals(asset) || isBaseFee(order, asset);
                if ((!directlyValued && !"VALUED".equals(c.getValuationStatus()))
                        || c.getAccountingAppliedAt() == null) {
                    return false;
                }
            }
        }
        return true;
    }

    private void processBuyOrder(OrderEntity order, BigDecimal executedDelta, BigDecimal quoteDelta, CommissionDelta
            commissionDelta) {
        BigDecimal totalBuyCost = quoteDelta.add(commissionDelta.usdtAmount());
        BigDecimal netQuantity = executedDelta.subtract(commissionDelta.btcAmount());

        if (netQuantity.compareTo(ZERO) < 0 && executedDelta.compareTo(ZERO) > 0) {
            throw new IllegalStateException("BUY net quantity cannot be negative when new quantity is being added. Order ID: " + order.getId());
        }

        if (netQuantity.compareTo(ZERO) == 0 && executedDelta.compareTo(ZERO) == 0) {
            // If no new quantity is being added, we only apply late cost adjustments (commissions)
            PositionEntity position = resolveBuyPosition(order);
            if (position == null) return;

            if (totalBuyCost.compareTo(ZERO) == 0 && commissionDelta.valuedThirdAssetRecords().isEmpty()) {
                return;
            }

            if (CLOSED.equals(position.getStatus()) || PARTIALLY_CLOSED.equals(position.getStatus())) {
                applyLateBuyAdjustment(position, totalBuyCost, netQuantity);
                order.setPosition(position);
                return;
            }

            // For OPEN positions, a commission-only update (netQuantity=0) should increase
            // the average entry price because it adds cost without adding quantity.
            // New Entry Price = (Old Total Cost + Cost Delta) / Total Quantity
            BigDecimal oldQuantity = zeroIfNull(position.getQuantity());
            BigDecimal oldEntryPrice = zeroIfNull(position.getEntryPrice());

            if (oldQuantity.compareTo(ZERO) > 0) {
                BigDecimal totalCost = oldEntryPrice.multiply(oldQuantity).add(totalBuyCost);
                BigDecimal newEntryPrice = totalCost.divide(oldQuantity, 12, RoundingMode.HALF_UP);
                position.setEntryPrice(newEntryPrice);
                positionRepository.save(position);
            }

            order.setPosition(position);
            return;
        }

        BigDecimal executionPrice = totalBuyCost.divide(netQuantity, 12, RoundingMode.HALF_UP);
        PositionEntity position = resolveBuyPosition(order);

        if (position == null) {
            PositionEntity newPosition = PositionEntity.builder()
                    .userId(order.getUser().getId())
                    .sessionId(order.getSessionId())
                    .market(order.getMarket())
                    .symbol(order.getSymbol())
                    .side(BUY)
                    .status(OPEN)
                    .entryPrice(executionPrice)
                    .quantity(netQuantity)
                    .remainingQuantity(netQuantity)
                    .commissionAccountingComplete(!commissionDelta.hasPendingThirdAssetCommission())
                    .sourceOrderDbId(order.getId())
                    .stopLossPrice(order.getPlannedStopLossPrice())
                    .takeProfitPrice(order.getPlannedTakeProfitPrice())
                    .openedAt(OffsetDateTime.now())
                    .build();
            position = positionRepository.save(newPosition);
            order.setPosition(position);
            return;
        }

        if (CLOSED.equals(position.getStatus())
                || (PARTIALLY_CLOSED.equals(position.getStatus()) && executedDelta.signum() == 0)) {
            // If position is closed, this is a late commission/execution.
            // We must retroactively increase the realized cost basis.
            applyLateBuyAdjustment(position, totalBuyCost, netQuantity);
            order.setPosition(position);
            return;
        }

        BigDecimal oldQuantity = zeroIfNull(position.getQuantity());
        BigDecimal oldRemaining = zeroIfNull(position.getRemainingQuantity());
        BigDecimal oldEntryPrice = zeroIfNull(position.getEntryPrice());

        BigDecimal totalQuantity = oldQuantity.add(netQuantity);
        BigDecimal totalCost = oldEntryPrice.multiply(oldQuantity).add(totalBuyCost);

        BigDecimal newEntryPrice = totalCost.divide(totalQuantity, 12, RoundingMode.HALF_UP);

        position.setEntryPrice(newEntryPrice);
        position.setQuantity(totalQuantity);
        position.setRemainingQuantity(oldRemaining.add(netQuantity));
        position.setStatus(OPEN);
        position.setClosedAt(null);

        if (position.getStopLossPrice() == null && order.getPlannedStopLossPrice() != null) {
            position.setStopLossPrice(order.getPlannedStopLossPrice());
        }
        if (position.getTakeProfitPrice() == null && order.getPlannedTakeProfitPrice() != null) {
            position.setTakeProfitPrice(order.getPlannedTakeProfitPrice());
        }

        positionRepository.save(position);
        order.setPosition(position);
    }

    private void applyLateBuyAdjustment(PositionEntity position, BigDecimal costDelta, BigDecimal qtyDelta) {
        log.info("Applying late buy adjustment: positionId={}, costDelta={}, qtyDelta={}", position.getId(), costDelta, qtyDelta);
        BigDecimal oldEntryPrice = zeroIfNull(position.getEntryPrice());
        BigDecimal totalQty = zeroIfNull(position.getQuantity());
        BigDecimal remainingQty = zeroIfNull(position.getRemainingQuantity());
        BigDecimal realizedQty = totalQty.subtract(remainingQty);

        BigDecimal newTotalCost = oldEntryPrice.multiply(totalQty).add(costDelta);
        BigDecimal newTotalQty = totalQty.add(qtyDelta);

        if (newTotalQty.compareTo(ZERO) <= 0) {
            throw new IllegalStateException("Total quantity cannot be zero or negative during adjustment. Position ID: " + position.getId());
        }

        BigDecimal newEntryPrice = newTotalCost.divide(newTotalQty, 12, RoundingMode.HALF_UP);
        log.info("Calculated newEntryPrice: {} (old: {}, totalCost: {}, totalQty: {})", newEntryPrice, oldEntryPrice, newTotalCost, newTotalQty);

        // Proportional redistribution:
        // The cost increase is spread across the already realized part and the remaining part.
        BigDecimal oldRealizedCost = oldEntryPrice.multiply(realizedQty);
        BigDecimal newRealizedCost = newEntryPrice.multiply(realizedQty);
        BigDecimal costIncreaseForRealized = newRealizedCost.subtract(oldRealizedCost);

        position.setEntryPrice(newEntryPrice);
        position.setQuantity(newTotalQty);
        // The coins may already be sold when the fee arrives; the fee then only raises the cost.
        position.setRemainingQuantity(remainingQty.add(qtyDelta).max(ZERO));
        if (position.getRemainingQuantity().signum() == 0 && !CLOSED.equals(position.getStatus())) {
            position.setStatus(CLOSED);
            position.setClosedAt(OffsetDateTime.now());
        }

        BigDecimal updatedRealizedCost = zeroIfNull(position.getRealizedCostBasis()).add(costIncreaseForRealized);
        position.setRealizedCostBasis(updatedRealizedCost);

        // Update Net PnL because cost basis increased
        BigDecimal grossPnl = zeroIfNull(position.getRealizedQuoteProceeds()).subtract(updatedRealizedCost);
        position.setRealizedGrossPnl(grossPnl);
        position.setRealizedNetPnl(grossPnl.subtract(zeroIfNull(position.getRealizedQuoteCommission())));

        log.info("Updated position {}: entryPrice={}, realizedCostBasis={}, realizedNetPnl={}",
            position.getId(), position.getEntryPrice(), position.getRealizedCostBasis(), position.getRealizedNetPnl());

        positionRepository.save(position);
    }

    private void processSellOrder(OrderEntity order, BigDecimal executedDelta, BigDecimal quoteDelta, CommissionDelta
            commissionDelta) {
        BigDecimal totalReduction = executedDelta.add(commissionDelta.btcAmount());

        if (totalReduction.compareTo(ZERO) <= 0 && commissionDelta.usdtAmount().compareTo(ZERO) <= 0 &&
                !commissionDelta.hasPendingThirdAssetCommission()) {
            return;
        }

        PositionEntity position = resolveSellPosition(order);
        if (CLOSED.equals(position.getStatus())) {
            if (executedDelta.compareTo(ZERO) == 0) {
                applyLateSellCommission(position, commissionDelta.btcAmount(), commissionDelta.usdtAmount(),
                        commissionDelta.hasPendingThirdAssetCommission());
                order.setPosition(position);
                return;
            }
            throw new IllegalStateException("Cannot apply SELL execution to closed position. Order ID: " +
                    order.getId());
        }

        BigDecimal remaining = zeroIfNull(position.getRemainingQuantity());
        if (totalReduction.compareTo(remaining) > 0) {
            throw new IllegalStateException("SELL quantity exceeds remaining position. Order ID: " + order.getId());
        }

        applySale(position, totalReduction, quoteDelta, commissionDelta.usdtAmount());
        order.setPosition(position);
    }

    /**
     * Books shares that left the account without a bot order (sold by hand at the broker) as sold at the
     * given price, so the ledger never asks the bot to sell more than the account holds.
     */
    @Transactional
    public void writeDownExternalSale(PositionEntity held, BigDecimal heldQuantity, BigDecimal price) {
        PositionEntity position = lockPosition(held.getId());
        BigDecimal sold = zeroIfNull(position.getRemainingQuantity()).subtract(heldQuantity.max(ZERO));
        if (sold.signum() <= 0 || CLOSED.equals(position.getStatus())) return;
        log.warn("Position {} shrank by {} outside the bot; booking it as sold at {}.", position.getId(), sold, price);
        applySale(position, sold, sold.multiply(price), ZERO);
    }

    private void applySale(PositionEntity position, BigDecimal soldQuantity, BigDecimal quoteDelta, BigDecimal feeDelta) {
        BigDecimal costBasisDelta = zeroIfNull(position.getEntryPrice()).multiply(soldQuantity);
        BigDecimal proceeds = zeroIfNull(position.getRealizedQuoteProceeds()).add(quoteDelta);
        BigDecimal quoteFees = zeroIfNull(position.getRealizedQuoteCommission()).add(feeDelta);
        BigDecimal realizedCost = zeroIfNull(position.getRealizedCostBasis()).add(costBasisDelta);
        BigDecimal grossPnl = proceeds.subtract(realizedCost);

        position.setRealizedQuoteProceeds(proceeds);
        position.setRealizedCostBasis(realizedCost);
        position.setRealizedGrossPnl(grossPnl);
        position.setRealizedQuoteCommission(quoteFees);
        position.setRealizedNetPnl(grossPnl.subtract(quoteFees));

        BigDecimal newRemaining = zeroIfNull(position.getRemainingQuantity()).subtract(soldQuantity);
        position.setRemainingQuantity(newRemaining);

        if (newRemaining.compareTo(ZERO) == 0) {
            position.setStatus(CLOSED);
            position.setClosedAt(OffsetDateTime.now());
        } else {
            position.setStatus(PARTIALLY_CLOSED);
        }

        positionRepository.save(position);
    }

    private void applyLateSellCommission(PositionEntity position, BigDecimal btcFee, BigDecimal usdtFee, boolean
            hasPendingThirdAssetCommission) {
        if (hasPendingThirdAssetCommission) position.setCommissionAccountingComplete(false);

        // Late SELL commissions:
        // BTC fee increases the cost basis of the part that was sold.
        // USDT fee is a direct deduction from realized Net PnL.
        BigDecimal additionalCost = zeroIfNull(position.getEntryPrice()).multiply(btcFee);
        BigDecimal totalCost = zeroIfNull(position.getRealizedCostBasis()).add(additionalCost);
        BigDecimal totalQuoteFees = zeroIfNull(position.getRealizedQuoteCommission()).add(usdtFee);
        BigDecimal grossPnl = zeroIfNull(position.getRealizedQuoteProceeds()).subtract(totalCost);

        position.setRealizedCostBasis(totalCost);
        position.setRealizedGrossPnl(grossPnl);
        position.setRealizedQuoteCommission(totalQuoteFees);
        position.setRealizedNetPnl(grossPnl.subtract(totalQuoteFees));
        positionRepository.save(position);
    }

    private PositionEntity resolveBuyPosition(OrderEntity order) {
        if (order.getPosition() != null) return lockPosition(order.getPosition().getId());

        List<PositionEntity> userPositions = positionRepository.findByUserIdAndSymbol(order.getUser().getId(),
                order.getSymbol());
        for (PositionEntity pos : userPositions) {
            if (order.getId().equals(pos.getSourceOrderDbId())) return lockPosition(pos.getId());
        }

        List<PositionEntity> activePositions = positionRepository.findOpenPositionsForUpdate(order.getUser().getId(),
                order.getSymbol());
        if (activePositions.size() == 1) {
            PositionEntity pos = activePositions.get(0);
            order.setPosition(pos);
            return pos;
        }
        return null;
    }

    private PositionEntity resolveSellPosition(OrderEntity order) {
        if (order.getPosition() != null) return lockPosition(order.getPosition().getId());
        List<PositionEntity> positions = positionRepository.findOpenPositionsForUpdate(order.getUser().getId(),
                order.getSymbol());
        if (positions.size() != 1) throw new IllegalStateException("Expected exactly one active position for SELL. Order ID: " + order.getId());
        PositionEntity pos = positions.get(0);
        order.setPosition(pos);
        return pos;
    }

    private PositionEntity resolvePositionForCommission(OrderEntity order) {
        if (order.getPosition() != null) return lockPosition(order.getPosition().getId());
        List<PositionEntity> positions = positionRepository.findByUserIdAndSymbol(order.getUser().getId(),
                order.getSymbol());
        for (PositionEntity pos : positions) {
            if (order.getId().equals(pos.getSourceOrderDbId())) return lockPosition(pos.getId());
        }
        List<PositionEntity> activePositions = positionRepository.findOpenPositionsForUpdate(order.getUser().getId(),
                order.getSymbol());
        if (activePositions.size() == 1) {
            PositionEntity pos = activePositions.get(0);
            order.setPosition(pos);
            return pos;
        }
        throw new IllegalStateException("Cannot safely determine position for late commission. Order ID: " +
                order.getId());
    }

    private PositionEntity lockPosition(Long positionId) {
        if (positionId == null) throw new IllegalStateException("Position ID cannot be null.");
        return positionRepository.findByIdForUpdate(positionId).orElseThrow(() -> new IllegalStateException("Position not found: " + positionId));
    }

    private CommissionDelta calculateCommissionDelta(OrderEntity order) {
        BigDecimal processedBtc = zeroIfNull(order.getProcessedBtcCommissionAmount());
        BigDecimal processedUsdt = zeroIfNull(order.getProcessedUsdtCommissionAmount());
        List<CommissionEntity> records = commissionRepository.findByOrder_Id(order.getId());

        BigDecimal currentBtc = ZERO;
        BigDecimal currentUsdt = ZERO;
        BigDecimal valuedThirdAssetUsdtDelta = ZERO;
        boolean hasPendingThirdAssetCommission = false;
        List<CommissionEntity> valuedThirdAssetRecords = new ArrayList<>();
        List<CommissionEntity> appliedCommissionRecords = new ArrayList<>();

        if (!records.isEmpty()) {
            for (CommissionEntity commission : records) {
                String asset = normalizeAsset(commission.getAsset());
                BigDecimal amount = zeroIfNull(commission.getAmount());
                // Older versions booked non-BTC base fees as a USDT cost; those records stay booked that way.
                boolean baseFee = isBaseFee(order, asset)
                        && (BTC.equals(asset) || !"VALUED".equals(commission.getValuationStatus()));
                boolean quoteFee = !baseFee && isQuoteFee(asset);
                if (commission.getAccountingAppliedAt() != null) {
                    if (baseFee) currentBtc = currentBtc.add(amount);
                    else if (quoteFee) currentUsdt = currentUsdt.add(amount);
                    continue;
                }

                if (baseFee) {
                    currentBtc = currentBtc.add(amount);
                    appliedCommissionRecords.add(commission);
                } else if (quoteFee) {
                    currentUsdt = currentUsdt.add(amount);
                    appliedCommissionRecords.add(commission);
                } else if (amount.compareTo(ZERO) > 0) {
                    if ("VALUED".equals(commission.getValuationStatus())
                            && commission.getValuedUsdtAmount() != null) {
                        valuedThirdAssetUsdtDelta = valuedThirdAssetUsdtDelta.add(commission.getValuedUsdtAmount());
                        valuedThirdAssetRecords.add(commission);
                        appliedCommissionRecords.add(commission);
                    } else {
                        hasPendingThirdAssetCommission = true;
                    }
                }
            }
        } else {
            String asset = normalizeAsset(order.getCommissionAsset());
            BigDecimal amount = zeroIfNull(order.getCommissionAmount());
            if (isBaseFee(order, asset)) currentBtc = amount;
            else if (isQuoteFee(asset)) currentUsdt = amount;
            else if (asset != null && amount.compareTo(ZERO) > 0 && !order.isProcessedUnsupportedCommission()) {
                hasPendingThirdAssetCommission = true;
            }
        }

        BigDecimal btcDelta = currentBtc.subtract(processedBtc);
        BigDecimal usdtDelta = currentUsdt.subtract(processedUsdt).add(valuedThirdAssetUsdtDelta);

        log.info("Commission Delta for Order {}: btcDelta={}, usdtDelta={}, totalBtc={}, totalUsdt={}, processedBtc={}, processedUsdt={}",
            order.getId(), btcDelta, usdtDelta, currentBtc, currentUsdt, processedBtc, processedUsdt);

        if (currentBtc.compareTo(processedBtc) < 0 || currentUsdt.compareTo(processedUsdt) < 0) {
            throw new IllegalStateException("Cumulative commission decreased. Order ID: " + order.getId());
        }

        return new CommissionDelta(
                btcDelta, currentBtc,
                usdtDelta, currentUsdt,
                hasPendingThirdAssetCommission, valuedThirdAssetRecords, appliedCommissionRecords);
    }

    /**
     * True when the fee was taken out of the traded coin itself, so fewer coins are held than were bought.
     * A sell of another coin never pays its fee that way: a BNB fee there comes from the separate BNB balance.
     * The amounts are kept in the "btc" fields, which predate support for other coins.
     */
    static boolean isBaseFee(OrderEntity order, String asset) {
        if (asset == null) return false;
        boolean base = order.getSymbol().toUpperCase(Locale.ROOT).startsWith(asset);
        if (!BTC.equals(asset)) return base && BUY.equalsIgnoreCase(order.getSide());
        // Orders of BTC-quoted pairs that an older version already booked this way keep their amounts.
        return base || order.getProcessedBtcCommissionAmount() != null && order.getProcessedBtcCommissionAmount().signum() > 0;
    }

    private static boolean isQuoteFee(String asset) {
        return "USDT".equals(asset) || BTC.equals(asset);
    }

    private BigDecimal zeroIfNull(BigDecimal value) { return value == null ? ZERO : value; }

    private String normalizeAsset(String asset) {
        return (asset == null || asset.isBlank()) ? null : asset.trim().toUpperCase(Locale.ROOT);
    }

    private record CommissionDelta(
            BigDecimal btcAmount, BigDecimal totalBtcCommission,
            BigDecimal usdtAmount, BigDecimal totalUsdtCommission,
            boolean hasPendingThirdAssetCommission, List<CommissionEntity> valuedThirdAssetRecords,
            List<CommissionEntity> appliedCommissionRecords) { }
}
