package ra.demo.security;

import io.jsonwebtoken.JwtException;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import ra.demo.model.enums.UserStatus;
import ra.demo.repository.UserRepository;

@Component
@RequiredArgsConstructor
public class ChatChannelSecurity implements ChannelInterceptor {
    private static final Set<String> INBOXES = Set.of("/user/queue/messages", "/user/queue/notifications");
    private static final String SEND = "/app/chat.sendMessage";
    private final JwtTokenProvider tokens;
    private final UserRepository users;

    // Keep only the routing identity and expiry, never a bearer token or a full account.
    private record Session(Long id, String email, long version, Instant expiresAt) {}
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        var headers = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (headers == null) throw denied();
        var command = headers.getCommand();
        String id = headers.getSessionId();
        if (headers.getMessageType() == SimpMessageType.HEARTBEAT || command == StompCommand.DISCONNECT) {
            return message;
        }
        if (id == null || id.isBlank()) throw denied();
        if (command == StompCommand.CONNECT || command == StompCommand.STOMP) {
            connect(headers, id);
            return message;
        }
        var session = sessions.get(id);
        if (session == null || headers.getUser() == null || !session.email().equals(headers.getUser().getName())) {
            throw denied();
        }
        if (command == StompCommand.UNSUBSCRIBE) return message;
        String destination = headers.getDestination();
        boolean allowed = destination != null && (command == StompCommand.SEND && SEND.equals(destination)
                || command == StompCommand.SUBSCRIBE && INBOXES.contains(destination));
        if (!allowed || !current(session)) throw denied();
        return message;
    }

    private void connect(StompHeaderAccessor headers, String id) {
        var auth = headers.getFirstNativeHeader("Authorization");
        if (auth == null || !auth.startsWith("Bearer ")) throw denied();
        JwtTokenProvider.Session verified;
        try {
            verified = tokens.verifySession(auth.substring(7));
        } catch (JwtException | IllegalArgumentException invalid) {
            throw denied();
        }
        var user = verified.account();
        var session = new Session(user.getId(), user.getEmail(), user.getSessionVersion(), verified.expiresAt());
        if (sessions.putIfAbsent(id, session) != null) throw denied();
        headers.setUser(UsernamePasswordAuthenticationToken.authenticated(
                user.getEmail(), null, new CustomUserDetails(user).getAuthorities()));
    }

    private boolean current(Session session) {
        return session != null && Instant.now().isBefore(session.expiresAt())
                && users.existsByIdAndEmailAndSessionVersionAndStatus(
                        session.id(), session.email(), session.version(), UserStatus.ACTIVE);
    }

    // A subscriber can stay idle after logout. Recheck before each private delivery as well.
    public ChannelInterceptor outbound() {
        return new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                var headers = message.getHeaders();
                if (SimpMessageHeaderAccessor.getMessageType(headers) != SimpMessageType.MESSAGE) return message;
                var id = SimpMessageHeaderAccessor.getSessionId(headers);
                return id != null && current(sessions.get(id)) ? message : null;
            }
        };
    }

    @EventListener
    public void disconnect(SessionDisconnectEvent event) {
        sessions.remove(event.getSessionId());
    }

    private static MessagingException denied() {
        return new MessagingException("Phiên hoặc kênh trò chuyện không hợp lệ.");
    }
}
