package ra.demo.security;

import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import ra.demo.model.entity.User;
import ra.demo.model.enums.UserRole;
import ra.demo.model.enums.UserStatus;
import ra.demo.repository.UserRepository;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ChatChannelSecurityTest {
    private final UserRepository users = mock(UserRepository.class);
    private final JwtTokenProvider tokens = mock(JwtTokenProvider.class);
    private final ChatChannelSecurity guard = new ChatChannelSecurity(tokens, users);
    private final MessageChannel channel = mock(MessageChannel.class);
    private static final String EMAIL = "tenant@example.org";
    private static final String SESSION = "socket1";
    private final User user = User.builder().id(1L).email(EMAIL).role(UserRole.TENANT)
            .status(UserStatus.ACTIVE).sessionVersion(3).build();

    @BeforeEach void setup() {
        when(tokens.verifySession("valid")).thenReturn(new JwtTokenProvider.Session(user, Instant.now().plusSeconds(120)));
        when(users.existsByIdAndEmailAndSessionVersionAndStatus(1L, EMAIL, 3, UserStatus.ACTIVE)).thenReturn(true);
    }

    private Message<byte[]> frame(StompCommand command, String destination) {
        var headers = StompHeaderAccessor.create(command);
        headers.setSessionId(SESSION);
        if (command == StompCommand.CONNECT) headers.setNativeHeader("Authorization", "Bearer valid");
        else headers.setUser(() -> EMAIL);
        if (destination != null) headers.setDestination(destination);
        headers.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
    }

    @Test void onlyTheTwoPrivateInboxesAndApplicationHandlerAreAllowed() {
        assertThrows(MessagingException.class, () -> guard.preSend(frame(StompCommand.SUBSCRIBE, "/user/queue/messages"), channel));
        guard.preSend(frame(StompCommand.CONNECT, null), channel);
        for (String path : new String[]{"/user/queue/messages", "/user/queue/notifications"}) {
            assertNotNull(guard.preSend(frame(StompCommand.SUBSCRIBE, path), channel));
            assertThrows(MessagingException.class, () -> guard.preSend(frame(StompCommand.SEND, path), channel));
        }
        assertNotNull(guard.preSend(frame(StompCommand.SEND, "/app/chat.sendMessage"), channel));
        for (String path : new String[]{"/topic/news", "/queue/messages", "/user/other/queue/messages", "/user/queue/*", null}) {
            assertThrows(MessagingException.class, () -> guard.preSend(frame(StompCommand.SUBSCRIBE, path), channel));
            assertThrows(MessagingException.class, () -> guard.preSend(frame(StompCommand.SEND, path), channel));
        }
    }

    @Test void revocationStopsDeliveriesAndSendsOnAnOpenConnection() {
        guard.preSend(frame(StompCommand.CONNECT, null), channel);
        var message = frame(StompCommand.MESSAGE, "/queue/messages");
        assertSame(message, guard.outbound().preSend(message, channel));
        when(users.existsByIdAndEmailAndSessionVersionAndStatus(1L, EMAIL, 3, UserStatus.ACTIVE)).thenReturn(false);
        assertNull(guard.outbound().preSend(message, channel));
        assertThrows(MessagingException.class, () -> guard.preSend(frame(StompCommand.SEND, "/app/chat.sendMessage"), channel));
    }

    @Test void disconnectRemovesRoutingStateAndAnExpiredConnectionCannotReceive() {
        var start = frame(StompCommand.CONNECT, null);
        guard.preSend(start, channel);
        var message = frame(StompCommand.MESSAGE, "/queue/notifications");
        guard.disconnect(new SessionDisconnectEvent(this, start, SESSION, CloseStatus.NORMAL));
        assertNull(guard.outbound().preSend(message, channel));
        when(tokens.verifySession("valid")).thenReturn(new JwtTokenProvider.Session(user, Instant.now().minusSeconds(1)));
        guard.preSend(frame(StompCommand.CONNECT, null), channel);
        assertNull(guard.outbound().preSend(message, channel));
    }
}
