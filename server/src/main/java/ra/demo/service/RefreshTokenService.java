package ra.demo.service;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.exception.ExpiredSessionException;
import ra.demo.model.entity.RefreshToken;
import ra.demo.model.entity.User;
import ra.demo.repository.RefreshTokenRepository;
import ra.demo.repository.UserRepository;

@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    private static final long REFRESH_TOKEN_EXPIRATION_DAYS = 7L;

    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;

    public Optional<RefreshToken> findByToken(String token) {
        return refreshTokenRepository.findByToken(token);
    }

    @Transactional
    public RefreshToken createRefreshToken(Long userId) {
        User user = userRepository.findLockedById(userId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));

        return issue(user);
    }

    @Transactional
    public RefreshToken createForSocialLogin(Long id, String email, long version) {
        var user = userRepository.findLockedById(id).orElseThrow(ExpiredSessionException::new);
        if (!email.equals(user.getEmail()) || user.getSessionVersion() != version
                || user.getStatus() != ra.demo.model.enums.UserStatus.ACTIVE
                || user.getRole() == ra.demo.model.enums.UserRole.ADMIN) {
            throw new ExpiredSessionException();
        }
        return issue(user);
    }

    private RefreshToken issue(User user) {
        refreshTokenRepository.deleteByUser(user);

        RefreshToken refreshToken = RefreshToken.builder()
                .user(user)
                .token(UUID.randomUUID().toString())
                .expiredAt(LocalDateTime.now().plusDays(REFRESH_TOKEN_EXPIRATION_DAYS))
                .build();

        return refreshTokenRepository.save(refreshToken);
    }

    public RefreshToken verifyExpiration(RefreshToken token) {
        if (!token.getExpiredAt().isAfter(LocalDateTime.now())) {
            refreshTokenRepository.delete(token);
            throw new ExpiredSessionException();
        }
        return token;
    }

    @Transactional
    public void deleteByUserId(Long userId) {
        userRepository.findLockedById(userId).ifPresent(user -> {
            user.revokeSessions();
            refreshTokenRepository.deleteByUser(user);
        });
    }

    @Transactional
    public void deleteByToken(String token) {
        if (token == null || token.isBlank()) return;
        // Serialize with sign-in. A delayed logout must not revoke the replacement session.
        refreshTokenRepository.findByToken(token)
                .flatMap(session -> userRepository.findLockedById(session.getUser().getId()))
                .ifPresent(user -> {
                    if (refreshTokenRepository.deleteByToken(token) > 0) user.revokeSessions();
                });
    }
}

