package com.tradeBot.trader.service;

import com.tradeBot.trader.entity.*;
import com.tradeBot.trader.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class FinancialAccuracyTest {

    @Mock private OrderRepository orderRepository;
    @Mock private PositionRepository positionRepository;
    @Mock private CommissionRepository commissionRepository;
    @Mock private TradeRepository tradeRepository;
    @Mock private CommissionValuationService commissionValuationService;

    @InjectMocks
    private PositionReconciliationService reconciliationService;

    private UserEntity user;

    @BeforeEach
    void setUp() {
        user = new UserEntity();
        user.setId(1L);
        user.setUsername("test_user");
    }

    private void mockCommonRepos(OrderEntity order, PositionEntity position) {
        when(orderRepository.findUnprocessedBotOrders(user.getId())).thenReturn(List.of(order));
        when(orderRepository.findByIdForUpdate(anyLong())).thenReturn(Optional.of(order));
        when(positionRepository.findByIdForUpdate(anyLong())).thenReturn(Optional.of(position));
        when(positionRepository.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    @DisplayName("Scenario 1: Late BUY commission should distribute cost proportionally")
    void testLateBuyCommissionProportionalDistribution() {
        PositionEntity position = PositionEntity.builder()
                .id(100L).userId(user.getId()).symbol("BTCUSDT").side("BUY").status("PARTIALLY_CLOSED")
                .entryPrice(new BigDecimal("100.0")).quantity(new BigDecimal("1.0"))
                .remainingQuantity(new BigDecimal("0.5")).realizedCostBasis(new BigDecimal("50.0"))
                .realizedQuoteProceeds(new BigDecimal("60.0")).realizedQuoteCommission(BigDecimal.ZERO)
                .build();

        OrderEntity order = new OrderEntity();
        order.setId(1L); order.setUser(user); order.setSymbol("BTCUSDT"); order.setSide("BUY");
        order.setQuantity(new BigDecimal("1.0")); order.setProcessedExecutedQuantity(new BigDecimal("1.0"));
        order.setCumulativeQuoteQty(new BigDecimal("100.0")); order.setProcessedQuoteQuantity(new BigDecimal("100.0"));
        order.setPosition(position);

        CommissionEntity lateComm = new CommissionEntity();
        lateComm.setOrder(order); lateComm.setAsset("USDT"); lateComm.setAmount(new BigDecimal("10.0"));
        lateComm.setValuationStatus("VALUED"); lateComm.setAccountingAppliedAt(null);

        mockCommonRepos(order, position);
        when(commissionRepository.findByOrder_Id(anyLong())).thenReturn(List.of(lateComm));

        reconciliationService.reconcileUserPositions(user);

        assertEquals(0, new BigDecimal("110.0").compareTo(position.getEntryPrice()));
        assertEquals(0, new BigDecimal("55.0").compareTo(position.getRealizedCostBasis()));
        assertNotNull(lateComm.getAccountingAppliedAt());
        assertTrue(lateComm.isAccountingProcessed());
    }

    @Test
    @DisplayName("Scenario 2: Late BUY commission on CLOSED position")
    void testLateBuyCommissionOnClosedPosition() {
        PositionEntity position = PositionEntity.builder()
                .id(101L).userId(user.getId()).symbol("BTCUSDT").side("BUY").status("CLOSED")
                .entryPrice(new BigDecimal("100.0")).quantity(new BigDecimal("1.0"))
                .remainingQuantity(BigDecimal.ZERO).realizedCostBasis(new BigDecimal("100.0"))
                .realizedQuoteProceeds(new BigDecimal("120.0")).realizedQuoteCommission(BigDecimal.ZERO)
                .build();

        OrderEntity order = new OrderEntity();
        order.setId(2L); order.setUser(user); order.setSymbol("BTCUSDT"); order.setSide("BUY");
        order.setQuantity(new BigDecimal("1.0")); order.setProcessedExecutedQuantity(new BigDecimal("1.0"));
        order.setCumulativeQuoteQty(new BigDecimal("100.0")); order.setProcessedQuoteQuantity(new BigDecimal("100.0"));
        order.setPosition(position);

        CommissionEntity lateComm = new CommissionEntity();
        lateComm.setOrder(order); lateComm.setAsset("USDT"); lateComm.setAmount(new BigDecimal("10.0"));
        lateComm.setValuationStatus("VALUED"); lateComm.setAccountingAppliedAt(null);

        mockCommonRepos(order, position);
        when(commissionRepository.findByOrder_Id(anyLong())).thenReturn(List.of(lateComm));

        reconciliationService.reconcileUserPositions(user);

        assertEquals(0, new BigDecimal("110.0").compareTo(position.getRealizedCostBasis()));
    }

    @Test
    @DisplayName("Scenario 3: Mixed Asset Commissions (BTC + USDT)")
    void testMixedAssetCommissions() {
        // Buy 1 BTC at 100 USDT. Total Cost = 100.
        PositionEntity position = PositionEntity.builder()
                .id(102L).userId(user.getId()).symbol("BTCUSDT").side("BUY").status("OPEN")
                .entryPrice(new BigDecimal("100.0")).quantity(new BigDecimal("1.0"))
                .remainingQuantity(new BigDecimal("1.0")).build();

        OrderEntity order = new OrderEntity();
        order.setId(3L); order.setUser(user); order.setSymbol("BTCUSDT"); order.setSide("BUY");
        order.setQuantity(new BigDecimal("1.0")); order.setProcessedExecutedQuantity(new BigDecimal("1.0"));
        order.setCumulativeQuoteQty(new BigDecimal("100.0")); order.setProcessedQuoteQuantity(new BigDecimal("100.0"));
        order.setPosition(position);

        // Late Commission: 0.001 BTC and 5 USDT
        CommissionEntity commBtc = new CommissionEntity();
        commBtc.setOrder(order); commBtc.setAsset("BTC"); commBtc.setAmount(new BigDecimal("0.001"));
        commBtc.setValuationStatus("VALUED"); commBtc.setAccountingAppliedAt(null);

        CommissionEntity commUsdt = new CommissionEntity();
        commUsdt.setOrder(order); commUsdt.setAsset("USDT"); commUsdt.setAmount(new BigDecimal("5.0"));
        commUsdt.setValuationStatus("VALUED"); commUsdt.setAccountingAppliedAt(null);

        mockCommonRepos(order, position);
        when(commissionRepository.findByOrder_Id(anyLong())).thenReturn(List.of(commBtc, commUsdt));

        reconciliationService.reconcileUserPositions(user);

        // New Net Qty = 1.0 - 0.001 = 0.999
        // New Total Cost = 100 (original) + 5 (USDT) = 105
        // New Entry Price = 105 / 0.999 = 105.105105105105
        BigDecimal expectedPrice = new BigDecimal("105.0").divide(new BigDecimal("0.999"), 12, RoundingMode.HALF_UP);
        assertEquals(0, expectedPrice.compareTo(position.getEntryPrice()), "Entry price should account for both BTC and USDT commissions");
        assertNotNull(commBtc.getAccountingAppliedAt());
        assertNotNull(commUsdt.getAccountingAppliedAt());
    }

    @Test
    @DisplayName("Scenario 4: Sequential Late Commissions")
    void testSequentialLateCommissions() {
        PositionEntity position = PositionEntity.builder()
                .id(103L).userId(user.getId()).symbol("BTCUSDT").side("BUY").status("OPEN")
                .entryPrice(new BigDecimal("100.0")).quantity(new BigDecimal("1.0"))
                .remainingQuantity(new BigDecimal("1.0")).build();

        OrderEntity order = new OrderEntity();
        order.setId(4L); order.setUser(user); order.setSymbol("BTCUSDT"); order.setSide("BUY");
        order.setQuantity(new BigDecimal("1.0")); order.setProcessedExecutedQuantity(new BigDecimal("1.0"));
        order.setCumulativeQuoteQty(new BigDecimal("100.0")); order.setProcessedQuoteQuantity(new BigDecimal("100.0"));
        order.setPosition(position);

        // First late commission: 10 USDT
        CommissionEntity comm1 = new CommissionEntity();
        comm1.setOrder(order); comm1.setAsset("USDT"); comm1.setAmount(new BigDecimal("10.0"));
        comm1.setValuationStatus("VALUED"); comm1.setAccountingAppliedAt(null);

        mockCommonRepos(order, position);
        when(commissionRepository.findByOrder_Id(anyLong())).thenReturn(List.of(comm1));

        reconciliationService.reconcileUserPositions(user);
        assertEquals(0, new BigDecimal("110.0").compareTo(position.getEntryPrice()));

        // Second late commission: 10 USDT (comes later)
        comm1.setAccountingAppliedAt(OffsetDateTime.now()); // Mark first as done
        CommissionEntity comm2 = new CommissionEntity();
        comm2.setOrder(order); comm2.setAsset("USDT"); comm2.setAmount(new BigDecimal("10.0"));
        comm2.setValuationStatus("VALUED"); comm2.setAccountingAppliedAt(null);

        when(commissionRepository.findByOrder_Id(anyLong())).thenReturn(List.of(comm1, comm2));

        reconciliationService.reconcileUserPositions(user);
        // Total Cost = 110 + 10 = 120. New Price = 120 / 1.0 = 120.0
        assertEquals(0, new BigDecimal("120.0").compareTo(position.getEntryPrice()));
    }

    @Test
    @DisplayName("Scenario 5: High Precision 'Dust' Calculation")
    void testHighPrecisionDust() {
        // Very small quantities to test rounding
        PositionEntity position = PositionEntity.builder()
                .id(104L).userId(user.getId()).symbol("BTCUSDT").side("BUY").status("OPEN")
                .entryPrice(new BigDecimal("100.00000001")).quantity(new BigDecimal("0.00010000"))
                .remainingQuantity(new BigDecimal("0.00010000")).build();

        OrderEntity order = new OrderEntity();
        order.setId(5L); order.setUser(user); order.setSymbol("BTCUSDT"); order.setSide("BUY");
        order.setQuantity(new BigDecimal("0.00010000")); order.setProcessedExecutedQuantity(new BigDecimal("0.00010000"));
        order.setCumulativeQuoteQty(new BigDecimal("0.01")); order.setProcessedQuoteQuantity(new BigDecimal("0.01"));
        order.setPosition(position);

        CommissionEntity lateComm = new CommissionEntity();
        lateComm.setOrder(order); lateComm.setAsset("USDT"); lateComm.setAmount(new BigDecimal("0.00001"));
        lateComm.setValuationStatus("VALUED"); lateComm.setAccountingAppliedAt(null);

        mockCommonRepos(order, position);
        when(commissionRepository.findByOrder_Id(anyLong())).thenReturn(List.of(lateComm));

        reconciliationService.reconcileUserPositions(user);

        // Total cost = (100.00000001 * 0.0001) + 0.00001 = 0.010000000001 + 0.00001 = 0.010010000001
        // New price = 0.010010000001 / 0.0001 = 100.10000001
        assertEquals(0, new BigDecimal("100.10000001").compareTo(position.getEntryPrice()));
    }

    @Test
    @DisplayName("Scenario 6: Applied commission records are idempotent")
    void doesNotApplyCommissionRecordsTwice() {
        PositionEntity position = PositionEntity.builder()
                .id(105L).userId(user.getId()).symbol("BTCUSDT").side("BUY").status("OPEN")
                .entryPrice(new BigDecimal("100.0")).quantity(new BigDecimal("1.0"))
                .remainingQuantity(new BigDecimal("1.0")).build();

        OrderEntity order = new OrderEntity();
        order.setId(6L); order.setUser(user); order.setSymbol("BTCUSDT"); order.setSide("BUY");
        order.setQuantity(new BigDecimal("1.0")); order.setProcessedExecutedQuantity(new BigDecimal("1.0"));
        order.setCumulativeQuoteQty(new BigDecimal("100.0")); order.setProcessedQuoteQuantity(new BigDecimal("100.0"));
        order.setCommissionSyncStatus("SYNCED");
        order.setPosition(position);

        CommissionEntity commission = new CommissionEntity();
        commission.setOrder(order); commission.setAsset("USDT"); commission.setAmount(new BigDecimal("10.0"));
        commission.setValuationStatus("PENDING");

        mockCommonRepos(order, position);
        when(commissionRepository.findByOrder_Id(anyLong())).thenReturn(List.of(commission));
        when(orderRepository.findByUserAndSymbolOrderByCreatedAtAsc(user, "BTCUSDT"))
                .thenReturn(List.of(order));

        assertEquals(1, reconciliationService.reconcileUserPositions(user));
        assertEquals(0, new BigDecimal("110.0").compareTo(position.getEntryPrice()));
        assertTrue(position.isCommissionAccountingComplete());

        assertEquals(0, reconciliationService.reconcileUserPositions(user));
        assertEquals(0, new BigDecimal("110.0").compareTo(position.getEntryPrice()));
    }

    @Test
    @DisplayName("Scenario 7: Valued third-asset BUY commission increases cost")
    void appliesValuedThirdAssetBuyCommission() {
        PositionEntity position = PositionEntity.builder()
                .id(106L).userId(user.getId()).symbol("BTCUSDT").side("BUY").status("OPEN")
                .entryPrice(new BigDecimal("100.0")).quantity(new BigDecimal("1.0"))
                .remainingQuantity(new BigDecimal("1.0")).build();

        OrderEntity order = processedOrder(7L, "BUY", position);
        CommissionEntity commission = valuedCommission(order, "BNB", "0.01", "3.0");

        mockCommonRepos(order, position);
        when(commissionRepository.findByOrder_Id(anyLong())).thenReturn(List.of(commission));

        assertEquals(1, reconciliationService.reconcileUserPositions(user));
        assertEquals(0, new BigDecimal("103.0").compareTo(position.getEntryPrice()));
        assertNotNull(commission.getAccountingAppliedAt());
    }

    @Test
    @DisplayName("Scenario 8: Pending third-asset commission keeps accounting incomplete")
    void leavesPendingThirdAssetCommissionUnapplied() {
        PositionEntity position = PositionEntity.builder()
                .id(107L).userId(user.getId()).symbol("BTCUSDT").side("BUY").status("OPEN")
                .entryPrice(new BigDecimal("100.0")).quantity(new BigDecimal("1.0"))
                .remainingQuantity(new BigDecimal("1.0")).commissionAccountingComplete(true).build();

        OrderEntity order = processedOrder(8L, "BUY", position);
        order.setCommissionSyncStatus("PENDING");
        CommissionEntity commission = new CommissionEntity();
        commission.setOrder(order); commission.setAsset("BNB"); commission.setAmount(new BigDecimal("0.01"));
        commission.setValuationStatus("PENDING");

        mockCommonRepos(order, position);
        when(commissionRepository.findByOrder_Id(anyLong())).thenReturn(List.of(commission));

        assertEquals(0, reconciliationService.reconcileUserPositions(user));
        assertFalse(position.isCommissionAccountingComplete());
        assertNull(commission.getAccountingAppliedAt());
    }

    @Test
    @DisplayName("Scenario 9: Valued third-asset SELL commission reduces net PnL")
    void appliesValuedThirdAssetSellCommission() {
        PositionEntity position = PositionEntity.builder()
                .id(108L).userId(user.getId()).symbol("BTCUSDT").side("BUY").status("CLOSED")
                .entryPrice(new BigDecimal("100.0")).quantity(new BigDecimal("1.0"))
                .remainingQuantity(BigDecimal.ZERO).realizedCostBasis(new BigDecimal("100.0"))
                .realizedQuoteProceeds(new BigDecimal("120.0")).realizedGrossPnl(new BigDecimal("20.0"))
                .realizedQuoteCommission(BigDecimal.ZERO).realizedNetPnl(new BigDecimal("20.0")).build();

        OrderEntity order = processedOrder(9L, "SELL", position);
        CommissionEntity commission = valuedCommission(order, "BNB", "0.01", "3.0");

        mockCommonRepos(order, position);
        when(commissionRepository.findByOrder_Id(anyLong())).thenReturn(List.of(commission));

        assertEquals(1, reconciliationService.reconcileUserPositions(user));
        assertEquals(0, new BigDecimal("3.0").compareTo(position.getRealizedQuoteCommission()));
        assertEquals(0, new BigDecimal("17.0").compareTo(position.getRealizedNetPnl()));
        assertNotNull(commission.getAccountingAppliedAt());
    }

    private static CommissionEntity unvaluedCommission(OrderEntity order, String asset, String amount) {
        CommissionEntity commission = new CommissionEntity();
        commission.setOrder(order); commission.setAsset(asset); commission.setAmount(new BigDecimal(amount));
        commission.setValuationStatus("PENDING");
        return commission;
    }

    private static PositionEntity ethPosition(String symbol, String status, String remaining) {
        return PositionEntity.builder().id(120L).userId(1L).symbol(symbol).side("BUY").status(status)
                .entryPrice(new BigDecimal("100")).quantity(BigDecimal.ONE).remainingQuantity(new BigDecimal(remaining)).build();
    }

    @Test
    @DisplayName("A buy fee paid in the bought coin lowers the quantity for every coin, once")
    void baseAssetBuyFeeReducesQuantity() {
        PositionEntity position = ethPosition("ETHUSDT", "OPEN", "1");
        OrderEntity order = processedOrder(20L, "BUY", position);
        order.setSymbol("ETHUSDT");
        CommissionEntity fee = unvaluedCommission(order, "ETH", "0.001");
        mockCommonRepos(order, position);
        when(commissionRepository.findByOrder_Id(anyLong())).thenReturn(List.of(fee));
        when(orderRepository.findByUserAndSymbolOrderByCreatedAtAsc(user, "ETHUSDT")).thenReturn(List.of(order));
        order.setCommissionSyncStatus("SYNCED");

        reconciliationService.reconcileUserPositions(user);
        reconciliationService.reconcileUserPositions(user);

        assertEquals(0, new BigDecimal("0.999").compareTo(position.getRemainingQuantity()));
        assertNotNull(fee.getAccountingAppliedAt());
        assertTrue(position.isCommissionAccountingComplete());
    }

    @Test
    @DisplayName("A base fee already booked as a USDT cost by an older version is left alone")
    void alreadyValuedBaseFeeIsNotBookedAgain() {
        PositionEntity position = ethPosition("ETHUSDT", "CLOSED", "0");
        OrderEntity order = processedOrder(21L, "BUY", position);
        order.setSymbol("ETHUSDT");
        order.setCommissionAmount(new BigDecimal("0.001"));
        order.setCommissionAsset("ETH");
        CommissionEntity fee = valuedCommission(order, "ETH", "0.001", "0.1");
        fee.setAccountingAppliedAt(java.time.OffsetDateTime.now());
        when(orderRepository.findUnprocessedBotOrders(user.getId())).thenReturn(List.of(order));
        when(orderRepository.findByIdForUpdate(anyLong())).thenReturn(Optional.of(order));
        when(commissionRepository.findByOrder_Id(anyLong())).thenReturn(List.of(fee));

        assertEquals(0, reconciliationService.reconcileUserPositions(user));
        assertEquals(0, BigDecimal.ZERO.compareTo(position.getRemainingQuantity()));
    }

    @Test
    @DisplayName("Selling a BTC-quoted pair books the BTC fee as money, not as sold coins")
    void quoteFeeInBtcDoesNotExceedThePosition() {
        PositionEntity position = ethPosition("ETHBTC", "OPEN", "1");
        OrderEntity order = processedOrder(22L, "SELL", position);
        order.setSymbol("ETHBTC");
        order.setQuantity(BigDecimal.ONE);
        order.setCumulativeQuoteQty(new BigDecimal("0.05"));
        order.setProcessedExecutedQuantity(BigDecimal.ZERO);
        order.setProcessedQuoteQuantity(BigDecimal.ZERO);
        CommissionEntity fee = unvaluedCommission(order, "BTC", "0.00005");
        mockCommonRepos(order, position);
        when(commissionRepository.findByOrder_Id(anyLong())).thenReturn(List.of(fee));

        reconciliationService.reconcileUserPositions(user);

        assertEquals("CLOSED", position.getStatus());
        assertEquals(0, new BigDecimal("0.00005").compareTo(position.getRealizedQuoteCommission()));
    }

    @Test
    @DisplayName("A late base fee that uses up the rest closes the position")
    void lateBaseFeeClosesAnEmptiedPosition() {
        PositionEntity position = ethPosition("ETHUSDT", "PARTIALLY_CLOSED", "0.001");
        OrderEntity order = processedOrder(23L, "BUY", position);
        order.setSymbol("ETHUSDT");
        CommissionEntity fee = unvaluedCommission(order, "ETH", "0.001");
        mockCommonRepos(order, position);
        when(commissionRepository.findByOrder_Id(anyLong())).thenReturn(List.of(fee));

        reconciliationService.reconcileUserPositions(user);

        assertEquals("CLOSED", position.getStatus());
        assertNotNull(position.getClosedAt());
    }

    @Test
    @DisplayName("A base fee that arrives after the sale raises the cost but never makes the rest negative")
    void lateBaseFeeOnClosedPositionKeepsRemainingAtZero() {
        PositionEntity position = ethPosition("ETHUSDT", "CLOSED", "0");
        position.setRealizedCostBasis(new BigDecimal("100"));
        position.setRealizedQuoteProceeds(new BigDecimal("110"));
        OrderEntity order = processedOrder(24L, "BUY", position);
        order.setSymbol("ETHUSDT");
        CommissionEntity fee = unvaluedCommission(order, "ETH", "0.2");
        mockCommonRepos(order, position);
        when(commissionRepository.findByOrder_Id(anyLong())).thenReturn(List.of(fee));

        reconciliationService.reconcileUserPositions(user);

        assertEquals(0, BigDecimal.ZERO.compareTo(position.getRemainingQuantity()));
        assertEquals("CLOSED", position.getStatus());
        assertEquals(0, new BigDecimal("125").compareTo(position.getRealizedCostBasis()));
    }

    private OrderEntity processedOrder(long id, String side, PositionEntity position) {
        OrderEntity order = new OrderEntity();
        order.setId(id); order.setUser(user); order.setSymbol("BTCUSDT"); order.setSide(side);
        order.setQuantity(new BigDecimal("1.0")); order.setProcessedExecutedQuantity(new BigDecimal("1.0"));
        order.setCumulativeQuoteQty(new BigDecimal("100.0")); order.setProcessedQuoteQuantity(new BigDecimal("100.0"));
        order.setCommissionSyncStatus("SYNCED"); order.setPosition(position);
        return order;
    }

    private CommissionEntity valuedCommission(OrderEntity order, String asset, String amount, String usdtValue) {
        CommissionEntity commission = new CommissionEntity();
        commission.setOrder(order); commission.setAsset(asset); commission.setAmount(new BigDecimal(amount));
        commission.setValuationStatus("VALUED"); commission.setValuedUsdtAmount(new BigDecimal(usdtValue));
        return commission;
    }
}
