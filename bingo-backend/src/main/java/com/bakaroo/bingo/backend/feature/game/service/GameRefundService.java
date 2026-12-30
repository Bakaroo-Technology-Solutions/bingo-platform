package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.money.MoneyValues;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerService;
import com.bakaroo.bingo.backend.feature.game.entity.*;
import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import com.bakaroo.bingo.backend.feature.notification.dto.TemplatedNotificationEventRequest;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService;
import com.bakaroo.bingo.backend.feature.wallet.entity.*;
import com.bakaroo.bingo.backend.feature.wallet.repository.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Refunds a cancelled, undrawn game to each player's wallet, preserving original promotional buckets. */
@Service
public class GameRefundService {
    private final TicketRepository tickets;
    private final WalletRepository wallets;
    private final WalletTransactionRepository transactions;
    private final FinancialLedgerService financialLedgerService;
    private final NotificationEventService notificationEvents;

    public GameRefundService(TicketRepository tickets, WalletRepository wallets,
            WalletTransactionRepository transactions, FinancialLedgerService financialLedgerService,
            NotificationEventService notificationEvents) {
        this.tickets = tickets;
        this.wallets = wallets;
        this.transactions = transactions;
        this.financialLedgerService = financialLedgerService;
        this.notificationEvents = notificationEvents;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void refund(GameSession session, Long actorUserId) {
        java.util.Map<Long, BigDecimal> refundedByPlayer = new java.util.LinkedHashMap<>();
        List<Ticket> sessionTickets = tickets.findBySessionIdOrderByIdAsc(session.getId());
        Map<Long, Ticket> ticketByOwner = new HashMap<>();
        for (Ticket ticket : sessionTickets) {
            ticketByOwner.putIfAbsent(ticket.getOwner().getId(), ticket);
        }
        Map<Long, Wallet> lockedWallets = new HashMap<>();
        for (Long ownerId : ticketByOwner.keySet().stream().sorted().toList()) {
            Ticket ticket = ticketByOwner.get(ownerId);
            wallets.findByOwnerId(ownerId).orElseGet(() ->
                    wallets.save(Wallet.create(ticket.getOwner(), session.getCurrencySnapshot())));
            Wallet wallet = wallets.findByOwnerIdForUpdate(ownerId).orElseThrow();
            lockedWallets.put(ownerId, wallet);
        }

        for (Ticket ticket : sessionTickets) {
            List<WalletTransaction> purchases = transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc("BINGO_TICKET", ticket.getId())
                    .stream().filter(tx -> tx.getTransactionType() == WalletTransactionType.TICKET_PURCHASE_DEBIT).toList();
            BigDecimal cash;
            BigDecimal promotional;
            if (purchases.size() == 1) {
                WalletTransaction original = purchases.getFirst();
                if (!ticket.getOperationId().equals(original.getOperationId())
                        || !ticket.getOwner().getId().equals(original.getWallet().getOwner().getId())
                        || !session.getCurrencySnapshot().equals(original.getCurrency())
                        || original.getTransferableBalanceBefore() == null || original.getTransferableBalanceAfter() == null
                        || original.getPromotionalBalanceBefore() == null || original.getPromotionalBalanceAfter() == null) {
                    throw new ConflictException("TICKET_REFUND_EVIDENCE_INVALID", "Reconcile the original ticket funding before refunding");
                }
                cash = original.getTransferableBalanceBefore().subtract(original.getTransferableBalanceAfter());
                promotional = original.getPromotionalBalanceBefore().subtract(original.getPromotionalBalanceAfter());
            } else {
                throw new ConflictException("TICKET_REFUND_EVIDENCE_MISSING",
                        "Player ticket purchase evidence is required for a refund");
            }
            if (cash.signum() < 0 || promotional.signum() < 0
                    || cash.add(promotional).compareTo(session.getTicketPriceSnapshot()) != 0) {
                throw new ConflictException("TICKET_REFUND_EVIDENCE_INVALID", "Refund must equal the original ticket price");
            }
            Wallet wallet = lockedWallets.get(ticket.getOwner().getId());
            if (!wallet.getCurrency().equals(session.getCurrencySnapshot())) throw new ConflictException("CURRENCY_MISMATCH", "Refund currency must match player wallet");
            BigDecimal beforeCash = wallet.getAvailableBalance();
            BigDecimal beforePromo = wallet.getPromotionalBalance();
            wallet.setAvailableBalance(MoneyValues.money(beforeCash.add(cash)));
            wallet.setPromotionalBalance(MoneyValues.money(beforePromo.add(promotional)));
            wallets.save(wallet);
            String operationId = UUID.nameUUIDFromBytes(
                    ("CANCELLED-TICKET-REFUND-" + ticket.getId()).getBytes(StandardCharsets.UTF_8)).toString();
            transactions.save(WalletTransaction.create(wallet, operationId, WalletTransactionType.TICKET_REFUND_CREDIT,
                    cash.add(promotional), beforeCash, wallet.getAvailableBalance(), beforePromo, wallet.getPromotionalBalance(),
                    wallet.getCurrency(), "CANCELLED_TICKET", ticket.getId(),
                    "Cancelled session #" + session.getId() + " ticket #" + ticket.getId() + " refund",
                    null, Instant.now()));
            financialLedgerService.reverseSource("BINGO_TICKET", ticket.getId().toString(), "TICKET_SALE",
                    "Cancelled session #" + session.getId() + " ticket #" + ticket.getId() + " refund",
                    actorUserId, Instant.now());
            refundedByPlayer.merge(ticket.getOwner().getId(), cash.add(promotional), BigDecimal::add);
        }
        for (var refund : refundedByPlayer.entrySet()) {
            Long playerId = refund.getKey();
            notificationEvents.enqueueTemplated(new TemplatedNotificationEventRequest(
                    "game-cancelled:session:" + session.getId() + ":player:" + playerId,
                    "GAME_CANCELLED", NotificationCategory.GAME, NotificationPriority.HIGH,
                    List.of(playerId), "/games/history/" + session.getId(), null,
                    java.util.Map.of("gameName", session.getSessionName(), "amount", refund.getValue(),
                            "currency", session.getCurrencySnapshot())));
        }
    }
}
