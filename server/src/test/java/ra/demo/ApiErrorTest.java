package ra.demo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import ra.demo.controller.common.AuthController;
import ra.demo.controller.common.CommonRoomController;
import ra.demo.controller.common.UserController;
import ra.demo.exception.CustomException;
import ra.demo.exception.ExpiredSessionException;
import ra.demo.exception.GlobalExceptionHandler;
import ra.demo.exception.OtpDeliveryException;
import ra.demo.model.entity.User;
import ra.demo.security.JwtTokenProvider;
import ra.demo.service.RefreshTokenService;
import ra.demo.service.common.CommonRoomService;
import ra.demo.service.common.OtpPrompt;
import ra.demo.service.common.UserService;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ApiErrorTest {
    private final CommonRoomService rooms = mock(CommonRoomService.class);
    private final UserService users = mock(UserService.class);
    private MockMvc mvc;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new CommonRoomController(rooms), new UserController(users),
                        new AuthController(users, mock(JwtTokenProvider.class), mock(RefreshTokenService.class)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 404, 409, 429})
    void preservesBusinessStatusAndMessage(int code) throws Exception {
        when(rooms.getRoomDetails(7L)).thenThrow(new CustomException("Yêu cầu không hợp lệ",code));
        mvc.perform(get("/api/rooms/7")).andExpect(status().is(code))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Yêu cầu không hợp lệ"));
    }

    @Test void neverEchoesUnexpectedOrDatabaseMessages() throws Exception {
        when(rooms.getRoomDetails(7L))
                .thenThrow(new IllegalStateException("private service detail"))
                .thenThrow(new DataAccessResourceFailureException("private storage detail"))
                .thenThrow(new DataIntegrityViolationException("private index name"))
                .thenThrow(new OptimisticLockingFailureException("private revision"))
                .thenThrow(new IllegalArgumentException("private argument"));
        for (int code : new int[]{500, 500, 409, 409, 400}) {
            mvc.perform(get("/api/rooms/7")).andExpect(status().is(code))
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.message").isNotEmpty())
                    .andExpect(content().string(not(containsString("private"))));
        }
    }

    @Test void preservesBindingErrorsAndMethodMetadata() throws Exception {
        mvc.perform(get("/api/rooms/invalid")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.id").isNotEmpty());
        mvc.perform(post("/api/auth/login").contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.password").isNotEmpty());
        mvc.perform(post("/api/auth/login").contentType("application/json").content("{"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false));
        mvc.perform(post("/api/rooms/7")).andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", containsString("GET")));
        verifyNoInteractions(rooms,users);
    }

    @Test void otpPromptKeepsItsChallengeAndDeliveryFailureIsRetryable() throws Exception {
        when(users.login(any())).thenThrow(new OtpPrompt("Xác thực thiết bị",false))
                .thenThrow(new OtpDeliveryException("test-id"));
        var login = post("/api/auth/login").contentType("application/json")
                .content("{\"email\":\"a@example.org\",\"password\":\"test\"}");
        mvc.perform(login).andExpect(status().isAccepted()).andExpect(jsonPath("$.otpRequired").value(true))
                .andExpect(jsonPath("$.newAddress").value(false)).andExpect(jsonPath("$.resendIn").exists());
        mvc.perform(login).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value(containsString("test-id")));
    }

    @Test void distinguishesRevokedSessionFromTemporaryStoreFailure() throws Exception {
        when(users.refreshToken(any())).thenThrow(new ExpiredSessionException())
                .thenThrow(new DataAccessResourceFailureException("private database detail"));
        var refresh = post("/api/auth/refresh").contentType("application/json").content("{\"refreshToken\":\"test\"}");
        mvc.perform(refresh).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.success").value(false));
        mvc.perform(refresh).andExpect(status().isServiceUnavailable())
                .andExpect(content().string(not(containsString("private"))));
    }

    @Test void serializingProfileDoesNotMutatePassword() throws Exception {
        var user = User.builder().id(7L).email("a@example.org").password("internal-test-value").build();
        when(users.getProfile(user.getEmail())).thenReturn(user);
        mvc.perform(get("/api/users/profile").principal(user::getEmail)).andExpect(status().isOk())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(content().string(not(containsString("internal-test-value"))));
        assertEquals("internal-test-value", user.getPassword());
    }
}
