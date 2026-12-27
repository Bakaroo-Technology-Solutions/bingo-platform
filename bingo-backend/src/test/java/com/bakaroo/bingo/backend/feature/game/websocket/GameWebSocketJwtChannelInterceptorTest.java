package com.bakaroo.bingo.backend.feature.game.websocket;

import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.bakaroo.bingo.backend.config.JwtProperties;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserDetailsService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.EthiopianPhoneNormalizer;
import com.bakaroo.bingo.backend.feature.auth.service.JwtService;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.lang.reflect.Proxy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;

class GameWebSocketJwtChannelInterceptorTest {

    UserRepository userRepository;
    EthiopianPhoneNormalizer phoneNormalizer;
    JwtService jwtService;
    BingoUserDetailsService userDetailsService;
    GameWebSocketJwtChannelInterceptor interceptor;
    com.bakaroo.bingo.backend.feature.community.service.GameAccessService gameAccess;

    User admin;
    User socketUser;

    @BeforeEach
    void setUp() {
        phoneNormalizer = new EthiopianPhoneNormalizer();
        jwtService = new JwtService(new JwtProperties("01234567890123456789012345678901", 3600L));
        userRepository = (UserRepository) Proxy.newProxyInstance(
                UserRepository.class.getClassLoader(),
                new Class<?>[] { UserRepository.class },
                (proxy, method, args) -> {
                    throw new UnsupportedOperationException("Repository should not be called in this test");
                });
        userDetailsService = new BingoUserDetailsService(userRepository, phoneNormalizer) {
            @Override
            public org.springframework.security.core.userdetails.UserDetails loadUserByUsername(String username) {
                return new BingoUserPrincipal(admin);
            }

            @Override
            public BingoUserPrincipal loadById(Long userId) {
                return new BingoUserPrincipal(socketUser.getId().equals(userId) ? socketUser : admin);
            }
        };
        gameAccess = org.mockito.Mockito.mock(com.bakaroo.bingo.backend.feature.community.service.GameAccessService.class);
        interceptor = new GameWebSocketJwtChannelInterceptor(jwtService, userDetailsService, gameAccess);

        admin = User.create("251911000001", "Admin One", "hash", AccountStatus.ACTIVE,        UserIdentityType.STAFF,
        Set.of(),
                Instant.parse("2026-01-01T00:00:00Z"));
        admin.setEmail("admin@example.com");
        org.springframework.test.util.ReflectionTestUtils.setField(admin, "id", 1L);
        socketUser = admin;
    }

    @Test
    void authenticatesConnectFramesWithBearerToken() {
        String token = jwtService.generateToken(admin);
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.addNativeHeader("Authorization", "Bearer " + token);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        Message<?> result = interceptor.preSend(message, null);

        assertThat(StompHeaderAccessor.wrap(result).getUser()).isNotNull();
    }

    @Test
    void rejectsMissingOrInvalidAuthorizationHeaders() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        assertThrows(IllegalArgumentException.class, () -> interceptor.preSend(message, null));
    }

    @Test
    void rejectsARevokedTokenOnWebsocketConnect() {
        String token = jwtService.generateToken(admin);
        admin.revokeSecurityTokens();
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.addNativeHeader("Authorization", "Bearer " + token);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThrows(IllegalArgumentException.class, () -> interceptor.preSend(message, null));
    }
    @Test
    void checksAuthoritativeMembershipForEverySessionSubscription() {
        var auth = connect("test-session", admin, null);
        var principal = (BingoUserPrincipal) auth.getPrincipal();
        var accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setSessionId("test-session");
        accessor.setDestination("/topic/session/42/draws");
        accessor.setUser(auth);
        var message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        interceptor.preSend(message, null);
        org.mockito.Mockito.verify(gameAccess).requireSessionAccess(42L, principal);
        org.mockito.Mockito.doThrow(new com.bakaroo.bingo.backend.common.exception.NotFoundException("ROOM_NOT_FOUND", "Room not found"))
            .when(gameAccess).requireSessionAccess(42L, principal);
        assertThrows(com.bakaroo.bingo.backend.common.exception.NotFoundException.class, () -> interceptor.preSend(message, null));
    }

    @Test
    void allowsAuthenticatedSubscriptionToPublicSessionStateUpdates() {
        var auth = connect("public-session", admin, null);
        var accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setSessionId("public-session");
        accessor.setDestination("/topic/sessions");
        accessor.setUser(auth);
        var message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThat(interceptor.preSend(message, null)).isSameAs(message);
        org.mockito.Mockito.verifyNoInteractions(gameAccess);
    }

    @Test
    void authenticatedPlayerCanSubscribeToOnlyTheirPrivateNotificationQueue() {
        User player = User.create("251911000002", "Player One", "hash", AccountStatus.ACTIVE, UserIdentityType.PLAYER,
        Set.of(UserRole.PLAYER), Instant.now());
        org.springframework.test.util.ReflectionTestUtils.setField(player, "id", 2L);
        String playerSessionId = jwtService.newPlayerSessionId();
        setPlayerSession(player, playerSessionId, Instant.now().plusSeconds(3600));
        socketUser = player;

        var accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setSessionId("player-session");
        accessor.setDestination("/user/queue/notifications");
        accessor.setUser(connect("player-session", player, playerSessionId));
        var message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        interceptor.preSend(message, null);
        assertThat(((org.springframework.security.core.Authentication) accessor.getUser()).getName()).isEqualTo("2");
    }

    @Test
    void rejectsCrossAccountAndNonCanonicalNotificationDestinations() {
        var auth = connect("admin-session", admin, null);
        for (String destination : java.util.List.of("/user/2/queue/notifications", "/user/queue/**",
                "/queue/notifications", "/user/queue/notifications/other")) {
            var accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
            accessor.setSessionId("admin-session");
            accessor.setDestination(destination);
            accessor.setUser(auth);
            var message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
            assertThrows(IllegalArgumentException.class, () -> interceptor.preSend(message, null));
        }
    }

    @Test
    void rejectsSubscriptionsAfterPlayerSessionReplacementOrTokenRevocation() {
        User player = User.create("251911000003", "Player Two", "hash", AccountStatus.ACTIVE, UserIdentityType.PLAYER,
        Set.of(UserRole.PLAYER), Instant.now());
        org.springframework.test.util.ReflectionTestUtils.setField(player, "id", 3L);
        String playerSessionId = jwtService.newPlayerSessionId();
        setPlayerSession(player, playerSessionId, Instant.now().plusSeconds(3600));
        socketUser = player;
        var auth = connect("replaced-player-session", player, playerSessionId);
        setPlayerSession(player, jwtService.newPlayerSessionId(), Instant.now().plusSeconds(3600));
        var subscribe = notificationSubscription("replaced-player-session", auth);
        assertThrows(IllegalArgumentException.class, () -> interceptor.preSend(subscribe, null));

        setPlayerSession(player, playerSessionId, Instant.now().plusSeconds(3600));
        var revokedAuth = connect("revoked-player-session", player, playerSessionId);
        player.revokeSecurityTokens();
        var revokedSubscribe = notificationSubscription("revoked-player-session", revokedAuth);
        assertThrows(IllegalArgumentException.class, () -> interceptor.preSend(revokedSubscribe, null));
    }

    @Test
    void rejectsExpiredWebsocketTokenWhenSubscribing() {
        var auth = connect("expired-player-session", admin, null);
        var contexts = (java.util.concurrent.ConcurrentMap<String, GameWebSocketJwtChannelInterceptor.GameWebSocketTokenContext>)
                org.springframework.test.util.ReflectionTestUtils.getField(interceptor, "sessionTokenContexts");
        contexts.put("expired-player-session", new GameWebSocketJwtChannelInterceptor.GameWebSocketTokenContext(
                admin.getId(), admin.getSecurityTokenVersion(), null, Instant.EPOCH));
        var subscribe = notificationSubscription("expired-player-session", auth);
        assertThrows(IllegalArgumentException.class, () -> interceptor.preSend(subscribe, null));
    }

    private Message<byte[]> notificationSubscription(String sessionId, org.springframework.security.core.Authentication auth) {
        var accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setSessionId(sessionId);
        accessor.setDestination("/user/queue/notifications");
        accessor.setUser(auth);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private static void setPlayerSession(User player, String sessionId, Instant expiresAt) {
        player.startPlayerSession(sessionId, expiresAt);
    }

    private org.springframework.security.core.Authentication connect(String sessionId, User user, String playerSessionId) {
        String token = jwtService.generateToken(user, playerSessionId);
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setSessionId(sessionId);
        accessor.addNativeHeader("Authorization", "Bearer " + token);
        var message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        return (org.springframework.security.core.Authentication) StompHeaderAccessor.wrap(interceptor.preSend(message, null)).getUser();
    }

    @Test
    void rejectsAnonymousAndWildcardSubscriptions() {
        var accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/topic/**");
        var message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        assertThrows(IllegalArgumentException.class, () -> interceptor.preSend(message, null));
    }

    @Test
    void clientsCannotInjectDrawEventsIntoBrokerTopics() {
        var accessor = StompHeaderAccessor.create(StompCommand.SEND);
        accessor.setDestination("/topic/session/42/draws");
        var message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        var config = new GameWebSocketSecurityConfig();
        var builder = org.springframework.security.messaging.access.intercept.MessageMatcherDelegatingAuthorizationManager.builder();
        var manager = config.messageAuthorizationManager(builder);
        var principal = new BingoUserPrincipal(admin);
        var auth = org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        assertThat(manager.authorize(() -> auth, message).isGranted()).isFalse();
    }
}
