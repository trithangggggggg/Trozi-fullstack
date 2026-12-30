package ra.demo.controller.common;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import ra.demo.model.entity.User;
import ra.demo.repository.UserRepository;

@RestController
@RequestMapping("/api/me/mascot")
@RequiredArgsConstructor
public class MascotController {
    private final UserRepository users;

    public record Color(@NotNull @Pattern(regexp = "mint|sky|lavender") String color) {}
    public record Position(@NotNull @DecimalMin("0") @DecimalMax("1") Double x,
                           @NotNull @DecimalMin("0") @DecimalMax("1") Double y) {}
    public record Preferences(String color, Position position) {
        static Preferences of(User user) {
            var position = user.getMascotX() == null || user.getMascotY() == null
                    ? null : new Position(user.getMascotX(), user.getMascotY());
            return new Preferences(user.getMascotColor() == null ? "mint" : user.getMascotColor(), position);
        }
    }

    private User owner(Principal principal) {
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    @GetMapping
    public Preferences read(Principal principal) {
        return Preferences.of(owner(principal));
    }

    @PutMapping("/color")
    @Transactional
    public Preferences color(Principal principal, @Valid @RequestBody Color choice) {
        var user = owner(principal);
        user.setMascotColor(choice.color());
        return Preferences.of(user);
    }

    @PutMapping("/position")
    @Transactional
    public Preferences move(Principal principal, @Valid @RequestBody Position point) {
        var user = owner(principal);
        user.setMascotX(point.x());
        user.setMascotY(point.y());
        return Preferences.of(user);
    }

    @DeleteMapping("/position")
    @Transactional
    public Preferences reset(Principal principal) {
        var user = owner(principal);
        user.setMascotX(null);
        user.setMascotY(null);
        return Preferences.of(user);
    }
}
