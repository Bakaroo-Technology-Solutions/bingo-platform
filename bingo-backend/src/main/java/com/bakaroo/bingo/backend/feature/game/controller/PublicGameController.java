package com.bakaroo.bingo.backend.feature.game.controller;

import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.game.dto.PlayerRoomResponse;
import com.bakaroo.bingo.backend.feature.game.dto.PlayerGameSessionResponse;
import com.bakaroo.bingo.backend.feature.game.dto.DrawEventResponse;
import com.bakaroo.bingo.backend.feature.game.dto.TicketPurchaseResponse;
import com.bakaroo.bingo.backend.feature.game.dto.TicketBulkPurchaseRequest;
import com.bakaroo.bingo.backend.feature.game.dto.TicketBulkPurchaseResponse;
import com.bakaroo.bingo.backend.feature.game.dto.TicketResponse;
import com.bakaroo.bingo.backend.feature.game.dto.WinClaimRequest;
import com.bakaroo.bingo.backend.feature.game.dto.WinClaimResponse;
import com.bakaroo.bingo.backend.feature.game.dto.PlayerGameHistoryResponse;
import com.bakaroo.bingo.backend.feature.game.dto.UnclaimedWinResponse;
import com.bakaroo.bingo.backend.feature.game.dto.PlayerTicketRegistrationRequest;
import com.bakaroo.bingo.backend.feature.game.dto.PlayerTicketRegistrationResponse;
import com.bakaroo.bingo.backend.feature.game.service.BingoGameService;
import com.bakaroo.bingo.backend.feature.game.service.PlayerTicketRegistrationService;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Game")
public class PublicGameController {

    private final BingoGameService bingoGameService;
    private final PlayerTicketRegistrationService ticketRegistrationService;

    public PublicGameController(BingoGameService bingoGameService,
            PlayerTicketRegistrationService ticketRegistrationService) {
        this.bingoGameService = bingoGameService;
        this.ticketRegistrationService = ticketRegistrationService;
    }

    @GetMapping("/rooms")
    @PreAuthorize("hasRole('PLAYER')")
    public List<PlayerRoomResponse> rooms() {
        return bingoGameService.listPlayerRooms();
    }

    @GetMapping("/rooms/{id}")
    @PreAuthorize("hasRole('PLAYER')")
    public PlayerRoomResponse room(@PathVariable Long id) {
        return bingoGameService.getPlayerRoom(id);
    }

    @GetMapping("/rooms/{id}/sessions")
    @PreAuthorize("hasRole('PLAYER')")
    public List<PlayerGameSessionResponse> roomSessions(@PathVariable Long id) {
        return bingoGameService.listPlayerRoomSessions(id);
    }

    @GetMapping("/sessions/active")
    @PreAuthorize("hasRole('PLAYER')")
    public List<PlayerGameSessionResponse> activeSessions() {
        return bingoGameService.listPlayerActiveSessions();
    }

    @GetMapping("/sessions")
    @PreAuthorize("hasRole('PLAYER')")
    public List<PlayerGameSessionResponse> sessions(@AuthenticationPrincipal BingoUserPrincipal principal) {
        return bingoGameService.listPlayerSessions(principal);
    }

    @GetMapping("/sessions/{id}")
    @PreAuthorize("hasRole('PLAYER')")
    public PlayerGameSessionResponse session(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        return bingoGameService.getPlayerSession(id, principal);
    }

    @GetMapping("/sessions/{id}/spectator-board")
    @PreAuthorize("hasRole('PLAYER')")
    public BingoGameService.SpectatorBoard spectatorBoard(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        return bingoGameService.getSpectatorBoard(id, principal);
    }

    @PostMapping("/sessions/{id}/tickets")
    @PreAuthorize("hasRole('PLAYER')")
    @ApiResponse(responseCode = "201", description = "Ticket purchased", useReturnTypeSchema = true)
    public ResponseEntity<TicketPurchaseResponse> purchaseTicket(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "X-Expected-Ticket-Price", required = false) BigDecimal expectedTicketPrice,
            @RequestHeader(value = "X-Expected-Currency", required = false) String expectedCurrency) {
        IdempotentResult<TicketPurchaseResponse> result = bingoGameService.purchaseTicket(id, principal,
                idempotencyKey, expectedTicketPrice, expectedCurrency);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/sessions/{id}/tickets/bulk")
    @PreAuthorize("hasRole('PLAYER')")
    public ResponseEntity<TicketBulkPurchaseResponse> purchaseTickets(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody TicketBulkPurchaseRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader(value = "X-Expected-Ticket-Price", required = false) BigDecimal expectedTicketPrice,
            @RequestHeader(value = "X-Expected-Currency", required = false) String expectedCurrency) {
        IdempotentResult<TicketBulkPurchaseResponse> result = bingoGameService.purchaseTickets(id, principal,
                request, idempotencyKey, expectedTicketPrice, expectedCurrency);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @GetMapping("/sessions/{id}/my-tickets")
    @PreAuthorize("hasRole('PLAYER')")
    public PageResponse<TicketResponse> myTickets(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.from(bingoGameService.getMyTickets(id, principal, pageable));
    }

    @GetMapping("/sessions/{id}/my-ticket-registration")
    @PreAuthorize("hasRole('PLAYER')")
    public PlayerTicketRegistrationResponse myTicketRegistration(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        return ticketRegistrationService.get(id, principal);
    }

    @org.springframework.web.bind.annotation.PutMapping("/sessions/{id}/my-ticket-registration")
    @PreAuthorize("hasRole('PLAYER')")
    public PlayerTicketRegistrationResponse saveMyTicketRegistration(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody PlayerTicketRegistrationRequest request) {
        return ticketRegistrationService.save(id, principal, request);
    }

    @GetMapping("/sessions/{id}/draws")
    @Operation(summary = "Replay ordered draws", description = "Returns draws with sequence numbers greater than afterSequence, ordered ascending.")
    public List<DrawEventResponse> draws(@PathVariable Long id, @RequestParam(required = false) Integer afterSequence) {
        return bingoGameService.getDrawsAfter(id, afterSequence);
    }

    @PostMapping("/tickets/{id}/win-claims")
    @PreAuthorize("hasRole('PLAYER')")
    @ApiResponse(responseCode = "409", description = "Eligible winning claims are submitted automatically by the server")
    public ResponseEntity<WinClaimResponse> submitWinClaim(@PathVariable Long id,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody WinClaimRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<WinClaimResponse> result = bingoGameService.submitWinClaim(id, principal, request,
                idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @GetMapping("/me/win-claims")
    @PreAuthorize("hasRole('PLAYER')")
    public PageResponse<WinClaimResponse> myWinClaims(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.from(bingoGameService.getMyWinClaims(principal, pageable));
    }

    @GetMapping("/me/unclaimed-wins")
    @PreAuthorize("hasRole('PLAYER')")
    public List<UnclaimedWinResponse> myUnclaimedWins(@AuthenticationPrincipal BingoUserPrincipal principal) {
        return bingoGameService.getPlayerUnclaimedWins(principal);
    }

    @GetMapping("/me/prize-entitlements")
    @PreAuthorize("hasRole('PLAYER')")
    public PageResponse<com.bakaroo.bingo.backend.feature.game.dto.PlayerPrizeEntitlementResponse> myPrizeEntitlements(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.from(bingoGameService.getMyPrizeEntitlements(principal, pageable));
    }

    @GetMapping("/me/game-history")
    @PreAuthorize("hasRole('PLAYER')")
    public PageResponse<PlayerGameHistoryResponse> myGameHistory(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.from(bingoGameService.getPlayerGameHistory(principal, pageable));
    }
}
