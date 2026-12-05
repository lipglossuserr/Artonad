package com.artonad.backend.responder;

import com.artonad.responder.ResponderProfileService;
import com.artonad.responder.dto.ResponderListItem;
import com.artonad.incident.dto.LocationDto;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ResponderControllerTest {

    @Test
    void shouldReturnEmptyListWhenNoRespondersExist() {

        ResponderProfileService service =
                mock(ResponderProfileService.class);

        when(service.listAll()).thenReturn(List.of());

        ResponderController controller =
                new ResponderController(service);

        List<ResponderListItem> result =
                controller.getResponders();

        assertNotNull(result);
        assertTrue(result.isEmpty());

        verify(service, times(1)).listAll();
    }

    @Test
    void shouldPreserveLegacyAndExtendedResponderFields() {

        ResponderProfileService service =
                mock(ResponderProfileService.class);

        Instant updatedAt =
                Instant.parse("2026-12-05T09:00:00Z");

        ResponderListItem responder = new ResponderListItem(
                7L,
                "Demo Lifeguard",
                "LIFEGUARD",
                false,
                new LocationDto(21.43, 92.01),
                21L,
                List.of("water_rescue"),
                "BUSY",
                updatedAt
        );

        when(service.listAll()).thenReturn(List.of(responder));

        ResponderController controller =
                new ResponderController(service);

        List<ResponderListItem> result =
                controller.getResponders();

        assertEquals(1, result.size());

        ResponderListItem item = result.get(0);

        assertEquals(7L, item.id());
        assertEquals("Demo Lifeguard", item.name());
        assertEquals("LIFEGUARD", item.role());
        assertFalse(item.available());
        assertEquals(21.43, item.location().lat(), 0.0001);
        assertEquals(92.01, item.location().lng(), 0.0001);
        assertEquals(21L, item.userId());
        assertEquals(List.of("water_rescue"), item.capabilityCodes());
        assertEquals("BUSY", item.status());
        assertEquals(updatedAt, item.locationUpdatedAt());

        verify(service, times(1)).listAll();
    }
}
