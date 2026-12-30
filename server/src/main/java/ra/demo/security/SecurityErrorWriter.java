package ra.demo.security;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import ra.demo.model.dto.response.ApiResponse;
import tools.jackson.databind.ObjectMapper;

/** Security filters run before MVC and cannot use the controller advice. */
@Component
@RequiredArgsConstructor
class SecurityErrorWriter {
    private final ObjectMapper json;

    void write(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(json.writeValueAsString(new ApiResponse(false, message)));
    }
}
