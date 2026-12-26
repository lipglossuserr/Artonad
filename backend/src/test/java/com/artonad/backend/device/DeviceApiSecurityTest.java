package com.artonad.backend.device;

import com.artonad.backend.security.JwtService;
import com.artonad.backend.security.SecurityConfig;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(
    controllers = DeviceController.class,
    properties = {
        "app.jwt.secret=artonad-isolated-test-secret-not-for-production"
    }
)
@Import({
    SecurityConfig.class,
    JwtService.class
})
class DeviceApiSecurityTest {

    private static final String VALID_BODY =
        "{\"token\":\"fcm-token-abc\",\"platform\":\"ANDROID\"}";

    @Autowired
    MockMvc mvc;

    @Autowired
    JwtService jwtService;

    @MockitoBean
    DeviceService deviceService;

    private String bearer(long id, String role) {

        return "Bearer "
            + jwtService.generateToken(id, role);
    }

    @Test
    void rejectsUnauthenticatedRequests() throws Exception {

        mvc.perform(post("/api/v1/devices")
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_BODY))
            .andExpect(status().isUnauthorized());

        mvc.perform(delete("/api/v1/devices/7"))
            .andExpect(status().isUnauthorized());

        verifyNoInteractions(deviceService);
    }

    @Test
    void registersDeviceForUserFromJwt() throws Exception {

        when(deviceService.register(eq(21L), any()))
            .thenReturn(new DeviceResponse(7L));

        mvc.perform(post("/api/v1/devices")
                .header("Authorization", bearer(21L, "TOURIST"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_BODY))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(7));

        verify(deviceService).register(eq(21L), any());
    }

    @Test
    void allFourRolesCanRegisterADevice() throws Exception {

        when(deviceService.register(eq(21L), any()))
            .thenReturn(new DeviceResponse(7L));

        for (String role : List.of(
                "TOURIST",
                "RESPONDER",
                "ADMIN",
                "COORDINATOR")) {

            mvc.perform(post("/api/v1/devices")
                    .header("Authorization", bearer(21L, role))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(VALID_BODY))
                .andExpect(status().isOk());
        }
    }

    @Test
    void rejectsBlankTokenAndUnsupportedPlatform() throws Exception {

        mvc.perform(post("/api/v1/devices")
                .header("Authorization", bearer(21L, "TOURIST"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"\",\"platform\":\"ANDROID\"}"))
            .andExpect(status().isBadRequest());

        mvc.perform(post("/api/v1/devices")
                .header("Authorization", bearer(21L, "TOURIST"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"abc\",\"platform\":\"WINDOWS\"}"))
            .andExpect(status().isBadRequest());

        verifyNoInteractions(deviceService);
    }

    @Test
    void ownerDeletesDeviceWith204() throws Exception {

        mvc.perform(delete("/api/v1/devices/7")
                .header("Authorization", bearer(21L, "TOURIST")))
            .andExpect(status().isNoContent());

        verify(deviceService).remove(7L, 21L);
    }

    @Test
    void deletingSomeoneElsesDeviceReturns404() throws Exception {

        doThrow(new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Device not found"))
            .when(deviceService).remove(7L, 22L);

        mvc.perform(delete("/api/v1/devices/7")
                .header("Authorization", bearer(22L, "TOURIST")))
            .andExpect(status().isNotFound());
    }
}